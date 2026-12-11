package ceres.tools

import kotlinx.serialization.json.*
import java.nio.file.*

class ReadFile : Tool { // works better than plain `cat`
  override val icon get() = " "
  override val def = ToolDefinition(
    name = "read",
    description = "Read a text file from the workspace.",
    parameters = buildJsonObject {
      put("type", "object")
      putJsonObject("properties") {
        putJsonObject("path") {
          put("type", "string")
          put("description", "relative file path")
        }
        putJsonObject("offset") {
          put("type", "integer")
          put("description",
          "char offset to start from (default 0)")
        }
      }
      putJsonArray("required") { add("path") }
    },
  )

  override fun run(args: JsonObject, ctx: ToolContext): String {
    val rel = args["path"]?.jsonPrimitive?.contentOrNull ?: return "error: missing 'path'"
    val off = (args["offset"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0)
    val text = Files.readString(ctx.resolve(rel))
    if (off > 0 && off >= text.length) return "error: offset past end (length ${text.length})"
    val end = minOf(off + 20_000, text.length)
    val out = text.substring(off, end)
    return if (end < text.length) "$out\n\n[truncated: ${text.length - end} chars left, continue with offset=$end]" else out
  }
}
