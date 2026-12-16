package ceres.tools

import kotlinx.serialization.json.*

class AskUserQuestion : Tool {
  override val icon get() = "?"

  override val def = ToolDefinition(
    name = "ask_user_question",
    description = "Ask the user one or more questions and return their answers.",
    parameters = buildJsonObject {
      put("type", "object")
      putJsonObject("properties") {
        putJsonObject("title") {
          put("type", "string")
          put("description", "Title displayed above the questions.")
        }
        putJsonObject("questions") {
          put("type", "array")
          put("items", buildJsonObject {
            put("type", "string")
          })
          put("description", "Questions to ask the user.")
        }
      }
      putJsonArray("required") {
        add("title")
        add("questions")
      }
    }
  )

  override fun run(args: JsonObject, ctx: ToolContext): String {
    val title = args["title"]?.jsonPrimitive?.contentOrNull
      ?: return "error: missing title"

    val questions = args["questions"]?.jsonArray
      ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
      ?.filter { it.isNotEmpty() }
      ?: return "error: missing questions"

    if (questions.isEmpty()) return "error: no questions provided"

    val fields = questions.mapIndexed { i, question ->
      AuthField(
        name = "q${i + 1}",
        label = question
      )
    }

    val answers = ctx.requestAuth(title, fields)
      ?: return "error: user cancelled or request timed out"

    ctx.confirm(question = "test")

    return buildString {
      questions.forEachIndexed { i, question ->
        appendLine("$question")
        appendLine(answers["q${i + 1}"] ?: "")
        if (i != questions.lastIndex) appendLine()
      }
    }
  }
}
