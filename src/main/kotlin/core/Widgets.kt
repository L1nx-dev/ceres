package ceres.core

import kotlinx.serialization.json.*
import java.util.UUID
import java.util.concurrent.*

class Widgets {
  private val pending = ConcurrentHashMap<String, CompletableFuture<JsonObject>>()

  fun isPending(id: String) = pending.containsKey(id)

  fun show(emit: (Event) -> Unit, kind: WidgetKind, data: JsonObject, timeoutSeconds: Long, cancel: Cancel?): JsonObject? {
    val id = UUID.randomUUID().toString()
    fun widgetEvent() = Event.Widget(id, kind.name, data.toString(), kind.awaitsReply, kind.persists)

    if (!kind.awaitsReply) {
      emit(widgetEvent())
      return null
    }

    val future = CompletableFuture<JsonObject>()
    pending[id] = future
    cancel?.setHook { future.cancel(false) }
    try {
      emit(widgetEvent())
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

data class WidgetKind(
  val name: String,
  val awaitsReply: Boolean,
  val persists: Boolean,
)

object WidgetKinds {
  private val all = listOf(
    WidgetKind("confirm", awaitsReply = true, persists = true),
    WidgetKind("auth", awaitsReply = true, persists = true),
  )
  private val byName = all.associateBy { it.name }

  fun find(name: String): WidgetKind? = byName[name]
}
