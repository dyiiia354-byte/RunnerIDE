package com.runner.ide.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.runner.ide.util.TaskNotificationManager
import java.util.concurrent.ConcurrentHashMap

/**
 * Принимает нажатия кнопок «Разрешить» / «Отклонить» из уведомления в шторке и на экране блокировки.
 *
 * ViewModel регистрирует обработчик через [registerConfirmationHandler] и снимает его в `onCleared()`.
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val approved = when (action) {
            ACTION_APPROVE_CONFIRMATION -> true
            ACTION_DECLINE_CONFIRMATION -> false
            else -> return
        }
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID)
        TaskNotificationManager.cancelConfirmationNotification(context)
        dispatchDecision(requestId, approved)
    }

    companion object {
        const val ACTION_APPROVE_CONFIRMATION = "com.runner.ide.action.APPROVE_CONFIRMATION"
        const val ACTION_DECLINE_CONFIRMATION = "com.runner.ide.action.DECLINE_CONFIRMATION"
        const val EXTRA_REQUEST_ID = "extra_confirmation_request_id"

        private val handlers = ConcurrentHashMap<String, (requestId: String?, approved: Boolean) -> Unit>()

        fun registerConfirmationHandler(
            ownerId: String,
            handler: (requestId: String?, approved: Boolean) -> Unit
        ) {
            handlers[ownerId] = handler
        }

        fun unregisterConfirmationHandler(ownerId: String) {
            handlers.remove(ownerId)
        }

        internal fun dispatchDecision(requestId: String?, approved: Boolean) {
            handlers.values.toList().forEach { handler ->
                runCatching { handler(requestId, approved) }
            }
        }
    }
}
