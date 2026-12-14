package ceres.gui.common

import kotlinx.serialization.json.*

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
fun WidgetRow(line: Line, onWidget: (Line, String, String) -> Unit) {
  val w = line.widget ?: return
  val spec = remember(w.id) { runCatching { Json.parseToJsonElement(w.data).jsonObject }.getOrNull() }
  val muted = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
  Box(Modifier.fillMaxWidth(), Alignment.CenterStart) {
    GlassPanel(Modifier.widthIn(max = 420.dp), blur = LocalTheme.current.blur) {
      DisableSelection {
        Column(Modifier.padding(12.dp)) {
          val answer = line.answer
          when {
            answer != null -> Text("${spec?.get("title")?.jsonPrimitive?.contentOrNull ?: w.kind} — $answer",
              color = muted, fontSize = 13.sp)
            spec != null && w.kind == "auth" -> AuthForm(spec) { status, body -> onWidget(line, status, body) }
            else -> Text("unsupported widget: ${w.kind}", color = muted, fontSize = 13.sp)
          }
        }
      }
    }
  }
}

@Composable
fun AuthForm(spec: JsonObject, onSubmit: (status: String, body: String) -> Unit) {
  val fields = remember(spec) { spec["fields"]?.jsonArray.orEmpty().map { it.jsonObject } }
  val values = remember { mutableStateMapOf<String, String>() }
  spec["title"]?.jsonPrimitive?.contentOrNull?.let { Text(it, fontWeight = FontWeight.Bold) }
  spec["message"]?.jsonPrimitive?.contentOrNull?.let { Text(it, fontSize = 13.sp) }
  fields.forEach { f ->
    val name = f.getValue("name").jsonPrimitive.content
    OutlinedTextField(
      values[name].orEmpty(), { values[name] = it }, Modifier.fillMaxWidth().padding(top = 8.dp),
      label = { Text(f["label"]?.jsonPrimitive?.contentOrNull ?: name) }, singleLine = true,
      visualTransformation = if (f["secret"]?.jsonPrimitive?.booleanOrNull == true) PasswordVisualTransformation()
                             else VisualTransformation.None,
    )
  }
  Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.End) {
    TextButton(onClick = { onSubmit("cancelled", """{"cancelled":true}""") }) { Text("Cancel") }
    TextButton(onClick = {
      onSubmit("submitted", buildJsonObject { putJsonObject("values") { values.forEach { (k, v) -> put(k, v) } } }.toString())
    }) { Text("Submit") }
  }
}
