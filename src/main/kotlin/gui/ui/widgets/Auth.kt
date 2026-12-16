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
fun AuthForm(spec: JsonObject, onSubmit: (status: String) -> Unit) {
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
    TextButton(onClick = { onSubmit("""{"cancelled":true,"answer":"cancelled"}""") }) { Text("Cancel") }
    TextButton(onClick = {
      onSubmit(buildJsonObject {
        putJsonObject("values") { values.forEach { (name, value) -> put(name, value) } }
        put("answer", "submitted")
      }.toString())
    }) { Text("Submit") }
  }
}
