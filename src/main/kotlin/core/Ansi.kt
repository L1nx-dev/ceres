package ceres.core

object Ansi {
  const val RESET = "\u001B[0m"

  const val RED = "\u001B[31m"
  const val GREEN = "\u001B[32m"
  const val YELLOW = "\u001B[33m"
  const val CYAN = "\u001B[36m"
  const val MAGENTA = "\u001B[35m"
  const val BLACK = "\u001B[30m"
  const val BLUE = "\u001B[34m"
  const val WHITE = "\u001B[37m"

  const val BG_BLACK = "\u001B[40m"
  const val BG_RED = "\u001B[41m"
  const val BG_GREEN = "\u001B[42m"
  const val BG_YELLOW = "\u001B[43m"
  const val BG_BLUE = "\u001B[44m"
  const val BG_MAGENTA = "\u001B[45m"
  const val BG_CYAN = "\u001B[46m"
  const val BG_WHITE = "\u001B[47m"

  const val BOLD = "\u001B[1m"
  const val DIM = "\u001B[2m"
  const val ITALIC = "\u001B[3m"
  const val UNDERLINE = "\u001B[4m"
  const val BLINK = "\u001B[5m"
  const val REVERSE = "\u001B[7m"
  const val HIDDEN = "\u001B[8m"
  const val STRIKETHROUGH = "\u001B[9m"

  const val CLEAR_SCREEN = "\u001B[2J"
  const val CLEAR_LINE = "\u001B[2K"
  const val CURSOR_HOME = "\u001B[H"
  const val CURSOR_HIDE = "\u001B[?25l"
  const val CURSOR_SHOW = "\u001B[?25h"

  fun bgRgb(r: Int, g: Int, b: Int) = "\u001B[48;2;$r;$g;${b}m"
  fun rgb(r: Int, g: Int, b: Int) = "\u001B[38;2;$r;$g;${b}m"

  fun cursorTo(row: Int, column: Int) = "\u001B[${row};${column}H"
}
