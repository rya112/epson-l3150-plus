package io.github.rya112.l3150plus

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.rya112.l3150plus.printer.Output
import io.github.rya112.l3150plus.printer.PrintState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps the app alive while a job is open, so locking the phone does not stop it. */
class PrintService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var observing = false
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val engine = (application as PlusApp).engine
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW),
        )
        ServiceCompat.startForeground(
            this, ID, notification(engine.state.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        if (!observing) {
            observing = true
            scope.launch {
                engine.state.collect { state ->
                    if (state is PrintState.Idle || (state is PrintState.Finished && !state.isOpen)) {
                        // With the id, a start that is still on its way is not dropped.
                        stopSelf(lastStartId)
                    } else {
                        manager.notify(ID, notification(state))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(state: PrintState): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val text = when (state) {
            is PrintState.Printing ->
                if (state.cancelling) getString(R.string.cancelling_title)
                else if (state.output == Output.OUT_OF_PAPER) getString(R.string.no_paper_notification)
                else if (state.output == Output.NEEDS_ATTENTION) getString(R.string.attention_notification)
                else getString(R.string.progress_sent, state.sent, state.pass.sides.size)
            is PrintState.WaitingForPaper -> getString(
                when (state.output) {
                    Output.OUT_OF_PAPER -> R.string.no_paper_notification
                    Output.NEEDS_ATTENTION -> R.string.attention_notification
                    Output.DONE -> R.string.output_done_text
                    else -> R.string.wait_notification
                },
            )
            is PrintState.Finished ->
                getString(
                    when (state.output) {
                        Output.OUT_OF_PAPER -> R.string.no_paper_notification
                        Output.NEEDS_ATTENTION -> R.string.attention_notification
                        else -> R.string.still_printing
                    },
                )
            is PrintState.Stopped -> getString(R.string.stopped_title)
            else -> ""
        }
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (state is PrintState.Printing) builder.setProgress(state.pass.sides.size, state.sent, state.connecting)
        return builder.build()
    }

    /** Everything was sent, but the printer is still being watched. */
    private val PrintState.Finished.isOpen get() = output in listOf(Output.COMING_OUT, Output.OUT_OF_PAPER, Output.NEEDS_ATTENTION)

    companion object {
        private const val CHANNEL = "printing"
        private const val ID = 1

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, PrintService::class.java))
        }
    }
}
