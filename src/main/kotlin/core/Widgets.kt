package ceres.core

import kotlinx.serialization.json.*
import java.util.UUID
import java.util.concurrent.*

class Widgets {
  private val pending = ConcurrentHashMap<String, CompletableFuture<JsonObject>>()

  fun ask(emit: (Event) -> Unit, kind: String, data: JsonObject, timeoutSec: Long, cancel: Cancel?): JsonObject? {
    val id = UUID.randomUUID().toString()
    val responseFuture = CompletableFuture<JsonObject>()
    pending[id] = responseFuture
    cancel?.setHook { responseFuture.cancel(false) }
    try {
      emit(Event.Widget(id, kind, data.toString()))
      return responseFuture.get(timeoutSec, TimeUnit.SECONDS)
        .takeUnless { it["cancelled"]?.jsonPrimitive?.booleanOrNull == true }
    } catch (_: TimeoutException) { return null
    } catch (_: CancellationException) { return null
    } finally { pending.remove(id); cancel?.setHook(null) }
  }

  fun respond(id: String, body: String): Boolean {
    val o = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return false
    return pending[id]?.complete(o) ?: false
  }
}
