package ceres.gui.common

import ceres.gui.common.widgets.*

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.ui.unit.*
import com.hrm.latex.renderer.LatexAutoWrap
import com.hrm.latex.renderer.model.LatexConfig
import com.hrm.latex.renderer.model.LatexTheme
import com.hrm.latex.renderer.model.LatexThemeColors
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.m3.*
import com.mikepenz.markdown.model.rememberMarkdownState
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.*
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import kotlinx.coroutines.delay
import org.intellij.markdown.ast.ASTNode

@Composable
fun MessageList(
  lines: List<Line>,
  listState: LazyListState = rememberLazyListState(),
  modifier: Modifier = Modifier,
  onWidget: (Line, String) -> Unit = { _, _ -> }
) {
  val grouped by remember(lines) { derivedStateOf { group(lines) } }
  val open = remember { mutableStateMapOf<Long, Boolean>() }

  var follow by remember { mutableStateOf(true) }
  var auto by remember { mutableStateOf(false) }

  LaunchedEffect(listState) {
    snapshotFlow { listState.isScrollInProgress }.collect { moving ->
      if (!moving && !auto) follow = !listState.canScrollForward
    }
  }
  LaunchedEffect(listState) {
    snapshotFlow { grouped.size to lines.lastOrNull()?.text?.length }.collect {
      if (follow && grouped.isNotEmpty()) {
        auto = true
        listState.scrollToItem(grouped.lastIndex, Int.MAX_VALUE)
        auto = false
      }
    }
  }

  SelectionContainer(modifier = modifier) {
    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      state = listState,
      contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      items(grouped, key = { it.key }) { item ->
        when (item) {
          is Single -> MessageRow(item.line, onWidget)
          is Steps -> StepsRow(item.lines, open[item.key] == true) { open[item.key] = open[item.key] != true }
        }
      }
    }
  }
}

@Composable
fun MessageRow(
  line: Line,
  onWidget: (Line, String) -> Unit = { _, _ -> }
) {
  when (line.role) {
    LineRole.USER -> Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) {
      GlassPanel(Modifier.widthIn(max = 560.dp), blur = LocalTheme.current.blur, tint = LocalTheme.current.user) {
        Text(line.text, Modifier.padding(12.dp))
      }
    }

    LineRole.AGENT -> Box(Modifier.fillMaxWidth(), Alignment.CenterStart) {
      GlassPanel(Modifier.widthIn(max = 900.dp), blur = LocalTheme.current.blur) {
        AgentMessage(line)
      }
    }

    LineRole.TOOL -> Box(Modifier.fillMaxWidth(), Alignment.CenterStart) {
      Text(
        line.text,
        Modifier.padding(horizontal = 8.dp).widthIn(max = 640.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
        fontSize = 12.sp,
      )
    }

    LineRole.ERROR -> Box(Modifier.fillMaxWidth(), Alignment.Center) {
      GlassPanel(Modifier.fillMaxWidth().widthIn(max = 640.dp), blur = 0.dp, tint = LocalTheme.current.error) {
        Text(line.text, Modifier.padding(12.dp))
      }
    }
    
    LineRole.WIDGET -> WidgetRow(line, onWidget)
    LineRole.THINKING -> {}
  }
}

sealed interface Item { val key: Long }
class Single(val line: Line) : Item { override val key get() = line.id }
class Steps(val lines: List<Line>) : Item { override val key get() = lines.first().id }

fun group(lines: List<Line>): List<Item> = buildList {
  var run = mutableListOf<Line>()
  fun flush() { if (run.isNotEmpty()) { add(Steps(run)); run = mutableListOf() } }
  for (l in lines) {
    if (l.role == LineRole.TOOL || l.role == LineRole.THINKING) run += l
    else { flush(); add(Single(l)) }
  }
  flush()
}

@Composable
fun StepsRow(lines: List<Line>, open: Boolean, onToggle: () -> Unit) {
  val muted = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
  val label = "${lines.size} " + if (lines.size == 1) "step" else "steps"
  Column(Modifier.padding(horizontal = 8.dp)) {
    Text((if (open) "▾ " else "▸ ") + label, Modifier.clickable(onClick = onToggle), color = muted, fontSize = 12.sp)
    AnimatedVisibility(open) {
      Column(Modifier.padding(start = 12.dp, top = 4.dp)) {
        lines.forEach { Text(it.text, color = muted, fontSize = 12.sp) }
      }
    }
  }
}

// TODO: Add entries here for languages not included in Highlights
val customHighlighters: Map<String, (body: String, theme: Theme) -> AnnotatedString> = mapOf()

@Composable
private fun AgentMessage(line: Line) {
  val components = markdownComponents(
    codeBlock = { CodeBox("", indentedBody(it.content, it.node)) },
    codeFence = { val (lang, body) = fenceParts(it.content, it.node); CodeBox(lang, body) },
  )
  val segs = remember(line.text) { splitMath(line.text) }
  Column(Modifier.padding(12.dp)) {
    segs.forEachIndexed { i, seg ->
      key(i) {
        when (seg) {
          is Md -> Markdown(
            rememberMarkdownState(seg.text, retainState = true, immediate = true),
            components = components,
          )
          is Tex -> MathBlock(seg.tex)
        }
      }
    }
  }
}

private fun fenceParts(content: String, node: ASTNode): Pair<String, String> {
  val s = node.startOffset.coerceIn(0, content.length)
  val e = node.endOffset.coerceIn(s, content.length)
  val lines = content.substring(s, e).lines()
  val lang = lines.firstOrNull().orEmpty().trim().trimStart('`', '~').trim().substringBefore(' ').lowercase()
  var body = lines.drop(1)
  val last = body.lastOrNull()?.trim()
  if (last != null && (last.startsWith("```") || last.startsWith("~~~"))) body = body.dropLast(1)
  return lang to body.joinToString("\n")
}

private fun indentedBody(content: String, node: ASTNode): String {
  val s = node.startOffset.coerceIn(0, content.length)
  val e = node.endOffset.coerceIn(s, content.length)
  return content.substring(s, e).lines()
    .joinToString("\n") { it.removePrefix("    ").removePrefix("\t") }
    .trimEnd('\n')
}

private fun highlight(body: String, lang: String, theme: Theme): AnnotatedString {
  customHighlighters[lang]?.let { f -> runCatching { f(body, theme) }.getOrNull()?.let { return it } }
  return runCatching {
    val found = Highlights.Builder()
      .code(body)
      .theme(SyntaxThemes.atom(darkMode = theme.dark))
      .language(SyntaxLanguage.getByName(lang) ?: SyntaxLanguage.DEFAULT)
      .build()
      .getHighlights()
    buildAnnotatedString {
      append(body)
      for (h in found) {
        val s = h.location.start.coerceIn(0, body.length)
        val e = h.location.end.coerceIn(s, body.length)
        when (h) {
          is ColorHighlight -> addStyle(SpanStyle(color = Color((h.rgb.toLong() and 0xFFFFFF) or 0xFF000000)), s, e)
          is BoldHighlight -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), s, e)
        }
      }
    }
  }.getOrElse { AnnotatedString(body) }
}

// desktop only
// TODO: Android LocalClipboard instead.
private fun copyText(s: String) {
  Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(s), null)
}

@Composable
private fun CodeBox(lang: String, body: String) {
  val theme = LocalTheme.current
  val text = remember(body, lang, theme.id) { highlight(body, lang, theme) }
  var copied by remember { mutableStateOf(false) }
  LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
  val muted = theme.text.copy(alpha = 0.5f)

  Column(
    Modifier.fillMaxWidth().padding(vertical = 4.dp)
      .clip(RoundedCornerShape(8.dp)).background(theme.codeBg),
  ) {
    DisableSelection {
      Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(lang.ifEmpty { "text" }, Modifier.weight(1f), color = muted, fontSize = 12.sp)
        Text(
          if (copied) "󰱑" else "󰄷",
          Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
            copyText(body); copied = true
          },
          color = muted, fontSize = 18.sp,
        )
      }
    }

    Text(
      text,
      Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
      color = theme.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp,
    )
  }
}

private sealed interface Seg
private class Md(val text: String) : Seg
private class Tex(val tex: String) : Seg

private val oneLineMath = Regex("""^(?:\$\$(.+)\$\$|\\\[(.+)\\])$""")

private fun splitMath(src: String): List<Seg> {
  if ("$$" !in src && "\\[" !in src) return listOf(Md(src))
  val out = mutableListOf<Seg>()
  val buf = StringBuilder()
  var math: StringBuilder? = null
  var fence = false
  fun flush() { if (buf.isNotBlank()) out += Md(buf.toString()); buf.clear() }

  for (line in src.lines()) {
    val t = line.trim()
    val m = math
    when {
      m != null -> {
        val closer = if (t.endsWith("$$")) "$$" else if (t.endsWith("\\]")) "\\]" else null
        if (closer != null) { m.append(t.removeSuffix(closer)); out += Tex(m.toString().trim()); math = null }
        else m.appendLine(line)
      }
      t.startsWith("```") || t.startsWith("~~~") -> { fence = !fence; buf.appendLine(line) }
      fence -> buf.appendLine(line)
      else -> {
        val one = oneLineMath.find(t)
        when {
          one != null -> { flush(); out += Tex(one.groupValues.drop(1).first { it.isNotEmpty() }.trim()) }
          (t.startsWith("$$") && !t.drop(2).contains("$$")) || (t.startsWith("\\[") && !t.contains("\\]")) ->
            { flush(); math = StringBuilder().apply { appendLine(t.drop(2)) } }
          else -> buf.appendLine(line)
        }
      }
    }
  }
  math?.let { buf.appendLine("$$"); buf.append(it) }
  flush()
  return out
}

@Composable
private fun MathBlock(tex: String) {
  val theme = LocalTheme.current
  val config = remember(theme.id) {
    val c = LatexThemeColors(color = theme.text, backgroundColor = Color.Transparent)
    LatexConfig(fontSize = 18.sp, theme = LatexTheme.auto(light = c, dark = c))
  }
  LatexAutoWrap(latex = tex, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), config = config)
}
