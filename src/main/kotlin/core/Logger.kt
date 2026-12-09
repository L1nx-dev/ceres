package ceres.core

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.io.File
import java.nio.file.Path

class Logger(val logFile: Path) {

  private fun time(): String {
    val now = LocalDateTime.now()
    val formatter = DateTimeFormatter.ofPattern("HH:mm:ss dd-MM-yyyy")
    return now.format(formatter)
  }
  
  private fun header(c: String, t: String): String {
    return  "${Ansi.RESET} ${Ansi.BOLD}[" + 
            "${c}${t}" +
            "${Ansi.RESET} ${Ansi.BOLD}] " +
            Ansi.RESET
  }

  fun addToLogFile(text: String){
    File(logFile.toString()).appendText(text + System.lineSeparator())
  }

  fun info(m: String) {
    println(time() + header(Ansi.BLUE, "INFO") + m)
    addToLogFile("[INFO]" + m)
  }

  fun warning(m: String) {
    println(time() + header(Ansi.YELLOW, "WARNING") + m)
    addToLogFile("[WARNING]" + m)
  }

  fun error(m: String) {
    println(time() + header(Ansi.RED, "ERROR") + m)
    addToLogFile("[ERROR]" + m)
  }
}
