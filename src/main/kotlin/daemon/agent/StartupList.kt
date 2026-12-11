package ceres.main

import ceres.system.*
import ceres.tools.Skills

class StartupList(private val xdg: Xdg) {
  private fun memories() = "# Available memories\n" + MemoryIndex.build(xdg.memory)

  private fun skills(): String {
    val items = Skills(xdg.skills).list()
    val body = if (items.isEmpty()) "(none)" else items.joinToString("\n") { "- ${it.name}: ${it.description}" }
    return "# Available skills (load with the `skill` tool)\n$body"
  }

  fun startup(): String = memories() + "\n\n" + skills()
}
