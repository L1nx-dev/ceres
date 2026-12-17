package ceres.main

import ceres.tools.*
import ceres.system.*
import ceres.core.*
import kotlinx.serialization.json.*
import java.nio.file.Path
import kotlin.io.path.div
import ceres.cli.Spinner
import kotlin.io.path.*

private val LISTING_REF = "startup-listing"

class Agent(
  val config: Config,
  private val xdg: Xdg,
  private val share: Share,
  private val store: Store,
  private val log: Logger
) {
  private val llm: ApiV1 = ApiV1(config) { rel -> runCatching { Images.dataUrl(ctx.resolve(rel)) }.getOrNull() }
  init { require(config.workDir.isNotBlank()) { "workDir mustn't be empty" } }

  private val ctx: ToolContext = ToolContext(
    root = Path.of(config.workDir).toRealPath(),
    config = config,
    ask = { msgs ->
      llm.request(
        msgs,
        emptyList(),
        model = config.summaryModel.ifBlank { config.model },
        think = false
      ).content.orEmpty()
    },
  )

  private val tools = Tools(xdg).list
  var widgets = Widgets()
  var cancel: Cancel? = null

  private var sid: Long = 0
  private var history: MutableList<Msg> = mutableListOf()

  private var memoryIndex = ""
  fun reloadMemory() { memoryIndex = MemoryIndex.build(xdg.memory) }

  private fun syncListing() {
    log.info("Sync")
    val now = StartupList(xdg).startup()
    val last = history.lastOrNull { it.ref == LISTING_REF } as? Msg.Text
    if (last != null && last.content.substringAfter('\n').trimStart() == now) return
    val head = if (last == null) "SYSTEM: available memories and skills"
               else "SYSTEM: memories/skills changed since this chat was last open"
    record(Msg.Text(Role.USER, "$head\n$now", source = Source.SYSTEM, ref = LISTING_REF))
  }

  private fun open(id: Long) {
    sid = id
    ctx.share = share.dir(id).createDirectories()
    history = store.load(id)
    if (history.isEmpty()) seed()
    syncListing()
    reloadMemory()
  }

  init {
    ctx.skills = xdg.skills
    ctx.widgets = widgets
    ctx.loadedRefs = { skillRefs(history) }
  }

  private fun skillRefs(msgs: List<Msg>): Set<String> =
    msgs.mapNotNull { (it as? Msg.ToolResult)?.ref?.takeIf { r -> r.startsWith("skill:") } }.toSet()

  fun skillReminder(): String? {
    val unloaded = skillRefs(store.load(sid, all = true)) - skillRefs(history)
    if (unloaded.isEmpty()) return null
    return "SYSTEM: these skill files were loaded earlier but after compaction are no longer in context; reload if needed:\n" +
      unloaded.sorted().joinToString("\n") {
        val n = it.removePrefix("skill:"); "- ${n.substringBefore('/')}: ${n.substringAfter('/', "SKILL.md")}"
      }
  }

  private fun seed() {
    val text = listOf("SOUL.md", "USER.md")
      .map { xdg.config / it }
      .filter { it.exists() }
      .map { it.readText().trim() }
      .filter { it.isNotEmpty() }
      .joinToString("\n\n")

    val bootFile = xdg.config / "boot.script"
    val shellOut = if (bootFile.exists()) {
      log.info("Running the boot script")
        val cmds = bootFile.readLines()
          .map { it.trim() }
          .filter { it.isNotEmpty() && !it.startsWith("#") }
        if (cmds.isEmpty()) ""
        else cmds.joinToString("\n") { cmd -> exec(cmd).trim() }
          .let { "# SYSTEM INFO\n$it" }
    } else ""

    val mainPrompt = javaClass
      .getResourceAsStream("/PROMPT.md")
      ?.bufferedReader()
      ?.use { it.readText().trim() }
      .orEmpty()

    val full = listOf(mainPrompt, text, shellOut).filter { it.isNotEmpty() }.joinToString("\n\n")
    log.info("Loaded the system prompt")

    if (full.isNotEmpty())
      record(Msg.Text(Role.SYSTEM, full, type = BlockType.PINNED, source = Source.SYSTEM))
  }

  private fun exec(cmd: String): String {
    val tool = tools["shell"] ?: run {
      log.error("No shell tool found")
      return "error: shell tool not found"
    }

    return runCatching {
      tool.run(buildJsonObject { put("command", cmd) }, ctx)
    }.getOrElse { "error: ${it.message}" }
  }

  private fun record(msg: Msg) {
    store.append(sid, msg)
    history += msg
  }


  fun chats(current: Long) = store.sessions(current)
  fun createChat(name: String?): Long = store.newSession(name)
  fun exists(id: Long) = store.exists(id)

  @OptIn(ExperimentalPathApi::class)
  fun removeChat(id: Long) {
    store.delete(id)
    share.dir(id).takeIf { it.exists() }?.deleteRecursively()
    if (id == sid) sid = -1
  }

  private fun argsOf(call: ToolCall): JsonObject =
    runCatching { Json.parseToJsonElement(call.arguments).jsonObject }.getOrDefault(JsonObject(emptyMap()))

  private fun iconOf(call: ToolCall): String =
    tools[call.name]?.iconFor(argsOf(call)) ?: ""

  fun widgetLine(stored: StoredWidget) = HistoryLine("WIDGET", buildJsonObject {
    put("id", stored.id)
    put("kind", stored.kind)
    put("data", stored.data)
    put("answer", stored.answer)
    put("pending", widgets.isPending(stored.id))
  }.toString())


  fun transcript(chat: Long): List<HistoryLine> = buildList {
    val widgetsAfter = store.loadWidgets(chat).groupBy { it.afterMessage }
    for (m in store.load(chat, all = true).filter { it.type == BlockType.CHAT && it.source != Source.SYSTEM }) when (m) {
      is Msg.Text -> when (m.role) {
        Role.USER -> add(HistoryLine("USER", m.content))
        Role.ASSISTANT -> add(HistoryLine("AGENT", m.content))
        else -> {}
      }
      is Msg.ToolCalls -> {
        m.content?.takeIf { it.isNotBlank() }?.let { add(HistoryLine("AGENT", it)) }
        for (c in m.calls) add(HistoryLine("TOOL", "${iconOf(c)} ${label(c)}"))
        widgetsAfter[m.id]?.forEach { add(widgetLine(it)) }
      }
      is Msg.ToolResult -> widgetsAfter[m.id]?.forEach { add(widgetLine(it)) }
      is Msg.Image -> if (m.source == Source.USER) add(HistoryLine("USER", "[image] ${m.path.substringAfterLast('/')}"))
    }
  }

  fun prompt(chat: Long, input: String, files: List<String>, cancel: Cancel, emit: (Event) -> Unit) {
    check(running.compareAndSet(false, true)) { "run already active" }
    try {
      ctx.emit = { event ->
        if (event is Event.Widget && event.persists)
          store.saveWidget(sid, history.lastOrNull()?.id ?: 0L, event.id, event.kind, event.data)
        if (event is Event.WidgetAnswer) store.saveWidgetAnswer(event.id, event.answer)
        emit(event)
      }

      if (chat != sid) open(chat)

      if (files.isNotEmpty())
        record(Msg.Text(Role.USER,
          "SYSTEM: new files:\n" + files.joinToString("\n") { "share/${it.substringAfter('/')}" },
          source = Source.SYSTEM))

      files.filter(Images::isImage).forEach { record(Msg.Image("share/${it.substringAfter('/')}")) }
      runLoop(input, cancel, emit)
      if (!cancel.cancelled && store.nameOf(chat) == null)
        store.rename(chat, generateTitle(input, ctx.ask))
    } finally { ctx.emit = null; running.set(false) }
  }

  private val running = java.util.concurrent.atomic.AtomicBoolean(false)
  val busy: Boolean get() = running.get()


  fun runLoop(
    input: String,
    cancel: Cancel,
    emit: (Event) -> Unit
  ) {
    ctx.cancel = cancel
    record(Msg.Text(Role.USER, input))
    val defs = tools.values.map { it.def }
    repeat(config.maxToolDepth) {
      val reply = try {
        llm.stream(history, defs, cancel) { emit(Event.Delta(it)) }
      } catch (e: Exception) {
        emit(if (cancel.cancelled) Event.Cancelled else Event.Error(e.message ?: "request failed"))
        return
      }
      if (cancel.cancelled) { emit(Event.Cancelled); return }

      val calls = reply.toolCalls
      if (calls.isNullOrEmpty()) {
        val text = reply.content.orEmpty()
        if (text.isNotBlank()) {
          record(Msg.Text(Role.ASSISTANT, text, source = Source.MODEL))
          emit(Event.Done(text))
          return
        }
        record(Msg.Text(Role.USER, "SYSTEM: cannot return an empty string", source = Source.SYSTEM))
        return@repeat
      }
      record(Msg.ToolCalls(calls, reply.content))
      for (call in calls) {
        record(
          if (cancel.cancelled) Msg.ToolResult(call.id, "error: cancelled", ok = false)
          else runTool(call, emit)
        )
      }
      if (cancel.cancelled) { emit(Event.Cancelled); return }
    }
    emit(Event.Error("step limit reached"))
  }

  private fun label(call: ToolCall): String {
    val first = runCatching {
      Json.parseToJsonElement(call.arguments).jsonObject.values.firstOrNull()?.jsonPrimitive?.contentOrNull
    }.getOrNull()
    return if (first == null) call.name else "${call.name}: ${first.replace(Regex("\\s+"), " ").take(120)}"
  }

  private fun runTool(call: ToolCall, emit: (Event) -> Unit): Msg.ToolResult {
    val tool = tools[call.name]
      ?: return Msg.ToolResult(call.id, "error: unknown tool ${call.name}", ok = false)
    val args = argsOf(call)
    emit(Event.ToolStart(call.id, label(call), tool.iconFor(args) ?: ""))
    val result = runCatching { tool.run(args, ctx) }.getOrElse { "error: ${it.message}" }
    val ok = !result.startsWith("error:")
    emit(Event.ToolEnd(call.id, ok, result))
    val pending = ctx.drainImages()
    val ref = ctx.takeRef()
    return Msg.ToolResult(call.id, result, ok = ok, ref = ref.takeIf { ok }, source = tool.source,
      images = if (ok) pending else emptyList())
  }
}
