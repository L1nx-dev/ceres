package ceres.main

private const val TITLE_INSTRUCTION =
  "Write a title of at most 5 words for a chat that starts with the user's message. " +
  "Use the message's language. Reply with the title only. Do not answer the message."

fun generateTitle(message: String, ask: (List<Msg>) -> String): String {
  val request = listOf(
    Msg.Text(Role.SYSTEM, TITLE_INSTRUCTION),
    Msg.Text(Role.USER, message.take(2000)),
  )
  val reply = runCatching { ask(request) }.getOrDefault("")
  return cleanTitle(reply) ?: cleanTitle(message.take(40)) ?: "untitled"
}

private fun cleanTitle(text: String): String? {
  val title = text.substringAfterLast("</think>")
    .lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
    ?.trim('"', '\'', '*', '#', '.', ' ')
  return title?.takeIf { it.length <= 40 && checkChatName(it) == null }
}
