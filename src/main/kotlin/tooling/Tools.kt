package ceres.tools

import kotlinx.serialization.json.JsonObject
import java.nio.file.*
import java.util.concurrent.TimeUnit
import ceres.system.*
import ceres.core.*
import ceres.main.Source
import ceres.system.Xdg
import ceres.main.Msg
import java.nio.file.Path
import kotlin.io.path.div
import java.nio.file.StandardCopyOption
import kotlinx.serialization.json.*

data class ToolDefinition(val name: String, val description: String, val parameters: JsonObject)

class AuthField(val name: String, val label: String = name, val secret: Boolean = false)

internal fun memName(s: String) = s.trim().removeSuffix(".md")

class ToolContext(
  val root: Path,
  val config: Config,
  val ask: (List<Msg>) -> String
) {
  var cancel: Cancel? = null
  private val pendingImages = mutableListOf<String>()

  var share: Path? = null

  var skills: Path? = null
  var widgets: Widgets? = null
  var emit: ((Event) -> Unit)? = null
  var loadedRefs: () -> Set<String> = { emptySet() } // skills in context

  private var resultRef: String? = null
  fun tagResult(ref: String) { resultRef = ref }
  fun takeRef(): String? = resultRef.also { resultRef = null }

  fun showWidget(kindName: String, data: JsonObject, timeoutSeconds: Long = 300): JsonObject? {
    val kind = WidgetKinds.find(kindName) ?: throw IllegalArgumentException("unknown widget kind: $kindName")
    val registry = widgets ?: return null
    val emitEvent = emit ?: return null
    return registry.show(emitEvent, kind, data, timeoutSeconds, cancel)
  }

  fun confirm(question: String, detail: String? = null): Boolean {
    val response = showWidget("confirm", buildJsonObject {
      put("question", question)
      detail?.let { put("detail", it) }
    })
    return response?.get("ok")?.jsonPrimitive?.booleanOrNull == true
  }

  fun requestAuth(title: String, fields: List<AuthField>, message: String? = null): Map<String, String>? {
    val r = showWidget("auth", buildJsonObject {
      put("title", title)
      message?.let { put("message", it) }
      putJsonArray("fields") {
        fields.forEach { f -> addJsonObject { put("name", f.name); put("label", f.label); put("secret", f.secret) } }
      }
    }) ?: return null
    val values = r["values"]?.jsonObject ?: return null
    return fields.associate { it.name to (values[it.name]?.jsonPrimitive?.contentOrNull ?: "") }
  }

  fun resolve(rel: String): Path {
    val p = root.resolve(rel).normalize()
    require(p.startsWith(root)) { "path outside workspace" }
    val virt = root.resolve("share")
    val s = share
    val (target, base) =
      if (s != null && p.startsWith(virt)) s.resolve(virt.relativize(p).toString()).normalize() to s
      else p to root
    var probe = target
    while (!Files.exists(probe, LinkOption.NOFOLLOW_LINKS)) probe = probe.parent
    require(probe.toRealPath().startsWith(base)) { "path outside workspace" }
    return target
  }

  fun attach(rel: String): String {
    val p = resolve(rel)
    require(Files.isRegularFile(p) && Images.isImage(p.fileName.toString())) { "not an image file: $rel" }
    pendingImages += root.relativize(root.resolve(rel).normalize()).toString()
    return "image attached: $rel"
  }

  fun drainImages(): List<String> = pendingImages.toList().also { pendingImages.clear() }

  fun exec(argv: List<String>, stdin: String?, timeoutSec: Long): String {
    val shareMount = share?.let { listOf("--bind", it.toString(), "/home/Ceres/share") } ?: emptyList()
    val skillsMount = skills?.let { listOf("--ro-bind", it.toString(), "/skills") } ?: emptyList()
    val bwrap = listOf(
      "bwrap",
      "--unshare-all",
      "--share-net",
      "--die-with-parent",
      "--new-session",
      "--clearenv",
      "--setenv", "PATH", "/run/current-system/sw/bin",
      "--setenv", "HOME", "/tmp",
      "--ro-bind", "/nix/store", "/nix/store",
      "--ro-bind", "/run/current-system/sw", "/run/current-system/sw",
      "--ro-bind", "/bin", "/bin",// nix only, TODO: fix
      "--ro-bind", "/usr", "/usr",// same
      "--proc", "/proc",
      "--dev", "/dev",
      "--tmpfs", "/tmp",
      "--tmpfs", "/etc",
      "--bind", root.toString(), "/home/Ceres",
      *shareMount.toTypedArray(),
      *skillsMount.toTypedArray(),
      "--chdir", "/Ceres",
      "--ro-bind", "/etc/resolv.conf", "/etc/resolv.conf",
      "--ro-bind", "/etc/ssl", "/etc/ssl",
      "--ro-bind", "/etc/static", "/etc/static",   // NixOS: /etc/ssl, /etc/resolv.conf etc. often symlink into here
      "--ro-bind", "/etc/passwd", "/etc/passwd",
      "--ro-bind", "/etc/localtime", "/etc/localtime",
      "--",
    )

    val p = ProcessBuilder(bwrap + argv).redirectErrorStream(true).start()
    cancel?.setHook { p.destroyForcibly() }

    try {
      val buf = java.io.ByteArrayOutputStream()
      val full = java.util.concurrent.atomic.AtomicBoolean(false)
      val reader = Thread {
        val chunk = ByteArray(4096)
        runCatching {
          while (!full.get()) {
            val n = p.inputStream.read(chunk); if (n < 0) break
            synchronized(buf) {
              buf.write(chunk, 0, minOf(n, 16_000 - buf.size()))
              if (buf.size() >= 16_000) full.set(true)
            }
          }
        }
      }.apply { isDaemon = true; start() }

      p.outputStream.use { if (stdin != null) it.write(stdin.toByteArray()) }
      reader.join(timeoutSec * 1000)
      val timedOut = reader.isAlive
      if (timedOut || full.get()) p.destroyForcibly()
      if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroyForcibly().waitFor()
      reader.join(1000)
      val text = synchronized(buf) { buf.toString(Charsets.UTF_8) }

      if (cancel?.cancelled == true) return "error: cancelled"
      if (timedOut) return "error: timeout after ${timeoutSec}s\n$text"
      if (full.get()) return "$text\n[output truncated at 16000 bytes, command killed]"
      val code = p.exitValue()
      return if (code == 0) text else "error: exit $code\n$text"
    } 

    finally {
      cancel?.setHook(null)
    }
  }
}

interface Tool {
  val source: Source get() = Source.TOOL
  val icon: String? get() = null
  val def: ToolDefinition
  fun iconFor(args: JsonObject): String? = icon
  fun run(args: JsonObject, ctx: ToolContext): String
}


class Tools(xdg: Xdg) {
  val skills = Skills(xdg.skills)
  val list = listOf<Tool>(
    AskUserQuestion(),
    ReadFile(),
    EditFile(),
    MakeFile(),
    WebSearch(),
    WebFetch(),
    Shell(),
    LoadImage(),
    Recall(xdg.memory, xdg.config / "SKETCHPAD.md"),
    LoadMemory(xdg.memory),
    LoadSkill(skills),
    Remember(xdg.config / "SKETCHPAD.md"),
  ).associateBy { it.def.name }
}
