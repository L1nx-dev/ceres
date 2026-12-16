package ceres.cli.widgets

import ceres.core.*
import ceres.cli.*
import kotlinx.serialization.json.*
import org.jline.reader.EndOfFileException
import org.jline.reader.LineReader
import org.jline.reader.UserInterruptException
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

private val supportedKinds = setOf("auth", "confirm")

fun showWidget(
  event: Event.Widget,
  promptReader: LineReader?,
  http: HttpClient,
  buildRequest: (String) -> HttpRequest.Builder,
  spinner: Spinner?,
) {
  val spec = runCatching { Json.parseToJsonElement(event.data).jsonObject }.getOrNull()
  if (spec == null || promptReader == null || !event.awaitsReply || event.kind !in supportedKinds) {
    println("[widget: ${event.kind}]")
    return
  }

  spinner?.pause()
  val answer = when (event.kind) {
    "confirm" -> askConfirmation(spec, promptReader)
    else -> askCredentials(spec, promptReader)
  }
  sendAnswer(event.id, answer, http, buildRequest)
  spinner?.start()
}

private fun askConfirmation(spec: JsonObject, promptReader: LineReader): JsonObject {
  println("${Ansi.BOLD}${spec["question"]?.jsonPrimitive?.contentOrNull ?: "?"}${Ansi.RESET}")
  spec["detail"]?.jsonPrimitive?.contentOrNull?.let { println(it) }

  val confirmed = try {
    promptReader.readLine("${Ansi.YELLOW}[y/N] ${Ansi.RESET}").trim().lowercase().startsWith("y")
  } catch (_: UserInterruptException) { false } catch (_: EndOfFileException) { false }

  return buildJsonObject {
    put("ok", confirmed)
    put("answer", if (confirmed) "yes" else "no")
  }
}

private fun askCredentials(spec: JsonObject, promptReader: LineReader): JsonObject {
  spec["title"]?.jsonPrimitive?.contentOrNull?.let { println("${Ansi.BOLD}$it${Ansi.RESET}") }
  spec["message"]?.jsonPrimitive?.contentOrNull?.let { println(it) }

  return try {
    buildJsonObject {
      putJsonObject("values") {
        for (field in spec["fields"]?.jsonArray.orEmpty()) {
          val fieldObject = field.jsonObject
          val name = fieldObject.getValue("name").jsonPrimitive.content
          val label = fieldObject["label"]?.jsonPrimitive?.contentOrNull ?: name
          val secret = fieldObject["secret"]?.jsonPrimitive?.booleanOrNull ?: false
          put(name, promptReader.readLine("${Ansi.YELLOW}$label: ${Ansi.RESET}",
            if (secret) '\u0000' else null))
        }
      }
      put("answer", "submitted")
    }
  } catch (_: UserInterruptException) { cancelledAnswer() } catch (_: EndOfFileException) { cancelledAnswer() }
}

private fun cancelledAnswer() = buildJsonObject {
  put("cancelled", true)
  put("answer", "cancelled")
}

private fun sendAnswer(
  widgetId: String,
  answer: JsonObject,
  http: HttpClient,
  buildRequest: (String) -> HttpRequest.Builder,
) {
  runCatching {
    http.send(
      buildRequest("/widget?id=${URLEncoder.encode(widgetId, Charsets.UTF_8)}")
        .POST(HttpRequest.BodyPublishers.ofString(answer.toString())).build(),
      HttpResponse.BodyHandlers.discarding(),
    )
  }
}
