package ceres.core

import kotlinx.serialization.json.*
import java.util.UUID
import java.util.concurrent.*

class Widgets {
  private val pending = ConcurrentHashMap<String, CompletableFuture<JsonObject>>()

  fun isPending(id: String) = pending.containsKey(id)

  fun ask(emit: (Event) -> Unit, kind: String, data: JsonObject, timeoutSeconds: Long, cancel: Cancel?): JsonObject? {
    val id = UUID.randomUUID().toString()
    val future = CompletableFuture<JsonObject>()
    pending[id] = future
    cancel?.setHook { future.cancel(false) }
    try {
      emit(Event.Widget(id, kind, data.toString()))
      val response = future.get(timeoutSeconds, TimeUnit.SECONDS)
      emit(Event.WidgetAnswer(id, response["answer"]?.jsonPrimitive?.contentOrNull ?: "answered"))
      return response
    } catch (_: TimeoutException) { return null
    } catch (_: CancellationException) { return null
    } finally { pending.remove(id); cancel?.setHook(null) }
  }

  fun respond(id: String, body: String): Boolean {
    val o = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return false
    return pending[id]?.complete(o) ?: false
  }
}
