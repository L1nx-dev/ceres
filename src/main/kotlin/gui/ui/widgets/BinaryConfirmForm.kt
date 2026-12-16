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
fun BinaryConfirmForm(spec: JsonObject, answer: String?, pending: Boolean, onRespond: (String) -> Unit) {
  val muted = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
  Text(spec["question"]?.jsonPrimitive?.contentOrNull ?: "?", fontWeight = FontWeight.Bold)
  spec["detail"]?.jsonPrimitive?.contentOrNull?.let { Text(it, fontSize = 13.sp) }
  when {
    answer != null -> Text("→ $answer", color = muted, fontSize = 13.sp)
    pending -> Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.End) {
      TextButton(onClick = { onRespond("""{"ok":false,"answer":"no"}""") }) { Text("No") }
      TextButton(onClick = { onRespond("""{"ok":true,"answer":"yes"}""") }) { Text("Yes") }
    }
    else -> Text("no answer", color = muted, fontSize = 13.sp)
  }
}
