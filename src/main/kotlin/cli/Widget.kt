package ceres.cli

import ceres.core.*
import kotlinx.serialization.json.*
import org.jline.reader.LineReader
import org.jline.reader.UserInterruptException
import org.jline.reader.EndOfFileException
import java.net.http.*
import org.jline.reader.impl.LineReaderImpl

fun widget(
  e: Event.Widget,
  pr: LineReader?,
  http: HttpClient,
  req: (String) -> HttpRequest.Builder,
  spinner: Spinner?,
  s: Boolean,
) {
  var streaming = s
  val spec = runCatching { Json.parseToJsonElement(e.data).jsonObject }.getOrNull()
  if (e.kind != "auth" || spec == null || pr == null) { println("[widget: ${e.kind}]"); return }

  spinner?.pause()
  if (streaming) { println(); streaming = false }
  spec["title"]?.jsonPrimitive?.contentOrNull?.let { println("${Ansi.BOLD}$it${Ansi.RESET}") }
  spec["message"]?.jsonPrimitive?.contentOrNull?.let { println(it) }

  val cancelled = buildJsonObject { put("cancelled", true) }
  val body = try {
    buildJsonObject {
      putJsonObject("values") {
        for (f in spec["fields"]?.jsonArray.orEmpty()) {
          val o = f.jsonObject
          val name = o.getValue("name").jsonPrimitive.content
          val label = o["label"]?.jsonPrimitive?.contentOrNull ?: name
          val secret = o["secret"]?.jsonPrimitive?.booleanOrNull ?: false
          put(name, pr.readLine("${Ansi.YELLOW}$label: ${Ansi.RESET}", if (secret) LineReaderImpl.NULL_MASK else null))
        }
      }
    }
  } catch (_: UserInterruptException) { cancelled } catch (_: EndOfFileException) { cancelled }

  runCatching {
    http.send(req("/widget?id=${java.net.URLEncoder.encode(e.id, Charsets.UTF_8)}")
      .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body.toString())).build(),
      java.net.http.HttpResponse.BodyHandlers.discarding())
  }
  spinner?.start()
}
