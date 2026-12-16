package ceres.gui.common

import ceres.core.*
import androidx.compose.runtime.*
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.io.path.*
import kotlinx.serialization.json.*
import androidx.compose.runtime.snapshots.Snapshot

data class ChatInfo(val id: Long, val name: String?, val updated: Long = 0)

class Notice(val id: Long, val text: String)

private fun toLine(id: Long, historyLine: HistoryLine): Line {
  if (historyLine.role != LineRole.WIDGET.name) return Line(id, LineRole.valueOf(historyLine.role), historyLine.text)
  val json = Json.parseToJsonElement(historyLine.text).jsonObject
  fun field(name: String) = json[name]?.jsonPrimitive?.contentOrNull
  val widget = Event.Widget(field("id")!!, field("kind")!!, field("data")!!,
    awaitsReply = json["awaitsReply"]?.jsonPrimitive?.booleanOrNull ?: false, persists = true)
  return Line(id, LineRole.WIDGET, "", widget, field("answer"), json["pending"]?.jsonPrimitive?.booleanOrNull ?: false)
}

interface ChatApi {
  val chat: Long
  fun prompt(text: String, files: List<String>, onReject: (String) -> Unit)
  fun command(id: Long, text: String): String
  fun upload(file: Path): String
  fun cancel()
  fun history(id: Long): List<HistoryLine>
  fun chats(): List<ChatInfo>
  fun create(name: String?): Long
  fun select(id: Long)
  fun connect()
  fun respond(id: String, body: String) {}
}

enum class LineRole { USER, AGENT, TOOL, ERROR, THINKING, WIDGET }

class Line(
  val id: Long,
  val role: LineRole,
  text: String,
  val widget: Event.Widget? = null,
  answer: String? = null,
  pending: Boolean = false,
) {
  var text by mutableStateOf(text)
  var answer by mutableStateOf(answer)
  var pending by mutableStateOf(pending)
}

class ChatView {
  val lines = mutableStateListOf<Line>()
  private var next = 0L

  @Synchronized fun add(role: LineRole, text: String) {
    val l = Line(next++, role, text)
    Snapshot.withMutableSnapshot { lines += l }
  }

  @Synchronized fun load(history: List<HistoryLine>) {
    val loaded = history.map { toLine(next++, it) }
    Snapshot.withMutableSnapshot { lines.clear(); lines.addAll(loaded) }
  }

  @Synchronized fun addWidget(widget: Event.Widget) {
    val line = Line(next++, LineRole.WIDGET, "", widget, pending = widget.awaitsReply)
    Snapshot.withMutableSnapshot { lines += line }
  }

  @Synchronized fun answerWidget(widgetId: String, answer: String) {
    lines.firstOrNull { it.widget?.id == widgetId }?.let { it.answer = answer; it.pending = false }
  }

  @Synchronized fun closePendingWidgets() {
    lines.forEach { if (it.pending) it.pending = false }
  }

  // @Synchronized fun expireWidgets() {
  //   lines.forEach { if (it.role == LineRole.WIDGET && it.answer == null) it.answer = "expired" }
  // }

  fun snapshot() = lines.filter { it.widget?.persists != false }.map { line ->
    val widget = line.widget
    if (widget == null) HistoryLine(line.role.name, line.text)
    else HistoryLine(line.role.name, buildJsonObject {
      put("id", widget.id)
      put("kind", widget.kind)
      put("awaitsReply", widget.awaitsReply)
      put("data", widget.data)
      put("answer", line.answer)
      put("pending", false)
    }.toString())
  }
}

class Cache(private val dir: Path) {
  init { dir.createDirectories() }

  fun save(id: Long, h: List<HistoryLine>) = runCatching {
    (dir / "$id.json").writeText(buildJsonArray {
      h.forEach { addJsonObject { put("role", it.role); put("text", it.text) } }
    }.toString())
  }
  fun load(id: Long): List<HistoryLine>? = runCatching {
    Json.parseToJsonElement((dir / "$id.json").readText()).jsonArray.map {
      val o = it.jsonObject
      HistoryLine(o.getValue("role").jsonPrimitive.content, o.getValue("text").jsonPrimitive.content)
    }
  }.getOrNull()

  fun forget(id: Long) {
    runCatching { (dir / "$id.json").deleteIfExists() }
    loadChats()?.let { saveChats(it.filter { c -> c.id != id }) }
  }

  fun saveChats(c: List<ChatInfo>) = runCatching {
    (dir / "chats.json").writeText(buildJsonArray {
      c.forEach { addJsonObject { put("id", it.id); put("name", it.name); put("updated", it.updated) } }
    }.toString())
  }
  fun loadChats(): List<ChatInfo>? = runCatching {
    Json.parseToJsonElement((dir / "chats.json").readText()).jsonArray.map {
      val o = it.jsonObject
      ChatInfo(o.getValue("id").jsonPrimitive.long, o["name"]?.jsonPrimitive?.contentOrNull,
        o["updated"]?.jsonPrimitive?.longOrNull ?: 0)
    }
  }.getOrNull()
}

class ChatState(private val api: ChatApi, private val cache: Cache) {
  private val views = ConcurrentHashMap<Long, ChatView>()
  private fun view(id: Long) = views.computeIfAbsent(id) { ChatView() }

  var current by mutableStateOf(api.chat)
    private set

  var busyChat by mutableStateOf<Long?>(null)
    private set

  var online by mutableStateOf(false)
    private set

  var chats by mutableStateOf(listOf<ChatInfo>())
    private set

  var draft by mutableStateOf(false)
    private set

  fun startDraft() { draft = true }

  private companion object { const val PENDING = -1L }

  val busy get() = busyChat != null
    val lines get() = view(current).lines
    val pending = mutableStateListOf<String>()

  fun remove(id: Long) {
    if (busy) return
    val wasCurrent = id == current
    thread(isDaemon = true) {
      toast(runCatching { api.command(if (wasCurrent) -1L else current, "/chat remove $id") }
        .getOrElse { "error: ${it.message}" })
      val list = runCatching { api.chats() }.getOrNull() ?: return@thread
      chats = list; cache.saveChats(list)
      if (list.any { it.id == id }) return@thread
      cache.forget(id); views.remove(id)
      if (wasCurrent) draft = true
      else if (!draft && list.none { it.id == current }) list.firstOrNull()?.let { select(it.id) }
    }
  }

  fun connect() = thread(isDaemon = true, name = "connect") {
    cache.loadChats()?.let { chats = it }
    cache.load(current)?.let { view(current).load(it) }
    while (!online) {
      runCatching {
        api.connect()
        current = api.chat
        val h = api.history(current)
        if (busyChat != current) view(current).load(h)
        cache.save(current, h)
        chats = api.chats().also { cache.saveChats(it) }
        online = true
      }
      if (!online) Thread.sleep(3000)
    }
  }

  fun refreshChats() = thread(isDaemon = true) {
    runCatching { chats = api.chats().also { cache.saveChats(it) } }
  }

  fun select(id: Long) {
    draft = false
    api.select(id); current = id
    thread(isDaemon = true) {
      runCatching { api.history(id) }
        .onSuccess { h ->
          online = true
          val v = view(id)
          if (busyChat != id || v.lines.isEmpty()) v.load(h)
          cache.save(id, h)
        }
        .onFailure {
          online = false
          val v = view(id)
          if (v.lines.isEmpty()) cache.load(id)?.let(v::load)
        }
    }
  }

  fun newChat(name: String?) = thread(isDaemon = true) {
    runCatching { api.create(name) }
      .onSuccess { select(it); refreshChats() }
      .onFailure { view(current).add(LineRole.ERROR, "error: ${it.message}") }
  }

  fun attach(file: Path) { pending += api.upload(file) }

  fun send(text: String) {
    if (busy) return
    if (!draft) { dispatch(current, text); return }
    busyChat = PENDING
    thread(isDaemon = true) {
      runCatching { api.create(null) }
        .onSuccess { id ->
          api.select(id); current = id; draft = false
          dispatch(id, text)
          refreshChats()
        }
        .onFailure { busyChat = null; toast("error: ${it.message}") }
    }
  }

  private fun dispatch(id: Long, text: String) {
    val files = pending.toList(); pending.clear()
    view(id).add(LineRole.USER, text); busyChat = id
    api.prompt(text, files) { err -> view(id).add(LineRole.ERROR, err); busyChat = null }
  }

  fun command(text: String) {
    if (busy) return
    val id = current
    view(id).add(LineRole.USER, text)
    thread(isDaemon = true) {
      val out = runCatching { api.command(id, text) }.getOrElse { "error: ${it.message}" }
      if (api.chat != id) select(api.chat)
      view(api.chat).add(LineRole.AGENT, out)
    }
  }

  val notices = mutableStateListOf<Notice>()
  private var noticeSeq = 0L

  @Synchronized fun toast(text: String) {
    notices += Notice(noticeSeq++, text)
    while (notices.size > 5) notices.removeAt(0)
  }

  @Synchronized fun dismiss(id: Long) { notices.removeAll { it.id == id } }

  fun commandOn(id: Long, text: String) {
    if (busy) return
    thread(isDaemon = true) {
      toast(runCatching { api.command(id, text) }.getOrElse { "error: ${it.message}" })
      val list = runCatching { api.chats() }.getOrNull() ?: return@thread
      chats = list; cache.saveChats(list)
      if (list.none { it.id == current }) list.firstOrNull()?.let { select(it.id) }
    }
  }

  fun cancel() = api.cancel()

  fun respond(line: Line, body: String) {
    line.widget?.let { api.respond(it.id, body) }
  }

  fun onEvent(chat: Long, e: Event) {
    val v = view(chat)
    when (e) {
      is Event.ToolStart -> { busyChat = chat; v.add(LineRole.TOOL, "${e.icon} ${e.label}") }
      is Event.ToolEnd -> {}

      is Event.Delta -> {
        busyChat = chat
        val last = v.lines.lastOrNull()
        if (last?.role == LineRole.AGENT) last.text += e.text else v.add(LineRole.AGENT, e.text)
      }

      is Event.Widget -> { busyChat = chat; v.addWidget(e) }
      is Event.WidgetAnswer -> v.answerWidget(e.id, e.answer)

      is Event.Done, is Event.Cancelled -> {
        busyChat = null
        cache.save(chat, v.snapshot()); refreshChats()
      }

      is Event.Error -> { v.add(LineRole.ERROR, e.message); busyChat = null }
    }
  }
}
