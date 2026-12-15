package ceres.gui.common.widgets

import kotlinx.serialization.json.*
import ceres.gui.common.*

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.selection.DisableSelection

@Composable
fun WidgetRow(line: Line, respond: (Line, String) -> Unit) {
  val widget = line.widget ?: return
  val spec = remember(widget.id) { runCatching { Json.parseToJsonElement(widget.data).jsonObject }.getOrNull() }
  val muted = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
  Box(Modifier.fillMaxWidth(), Alignment.CenterStart) {
    GlassPanel(Modifier.widthIn(max = 420.dp), blur = LocalTheme.current.blur) {
      DisableSelection {
        Column(Modifier.padding(12.dp)) {
          when {
            spec == null -> Text("invalid widget", color = muted, fontSize = 13.sp)
            widget.kind == "confirm" -> BinaryConfirmForm(spec, line.answer, line.pending) { respond(line, it) }
            widget.kind == "auth" && line.pending && line.answer == null -> AuthForm(spec) { respond(line, it) }
            widget.kind == "auth" -> Text(
              "${spec["title"]?.jsonPrimitive?.contentOrNull ?: "login"} — ${line.answer ?: "no answer"}",
              color = muted, fontSize = 13.sp)
            else -> Text("unsupported widget: ${widget.kind}", color = muted, fontSize = 13.sp)
          }
        }
      }
    }
  }
}

