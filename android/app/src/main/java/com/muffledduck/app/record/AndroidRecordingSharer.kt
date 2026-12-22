package com.muffledduck.app.record

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider

/** Offers a recording to other apps through Android's share sheet, as a read-only audio/wav content URI. */
class AndroidRecordingSharer(private val context: Context) : RecordingSharer {
    override fun share(recording: Recording) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.recordings", recording.file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("audio/wav")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The share sheet itself reads the URI through the clip data.
        send.clipData = ClipData.newRawUri(recording.file.name, uri)
        // The context is the application's, not an Activity's: the chooser needs its own task.
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
