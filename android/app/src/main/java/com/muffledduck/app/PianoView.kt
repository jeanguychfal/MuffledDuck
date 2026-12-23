package com.muffledduck.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase

/**
 * One-octave piano keyboard (C4 to B4, white and black keys). Several fingers and sliding
 * across the keys are supported. [onNoteChanged] receives the note that should sound,
 * or null when every key is released.
 */
class PianoView(context: Context) : View(context) {
    var onNoteChanged: (Note?) -> Unit = {}

    private val heldNotes = HeldNotes()
    private var sounding: Note? = null
    private var layout = PianoLayout(0f, 0f)
    private val density = resources.displayMetrics.density

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = PianoStyle.BORDER_WIDTH * density
        color = PianoStyle.BORDER
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    init {
        contentDescription = phrase(Phrases.pianoDescription)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layout = PianoLayout(w.toFloat(), h.toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        val held = heldNotes.held
        for (note in Note.whiteKeys) {
            val key = layout.bounds(note)
            fill.color = if (note in held) PianoStyle.WHITE_PRESSED else PianoStyle.WHITE
            canvas.drawRect(key.left, key.top, key.right, key.bottom, fill)
            canvas.drawRect(key.left, key.top, key.right, key.bottom, border)
            text.color = PianoStyle.WHITE_TEXT
            text.textSize = PianoStyle.WHITE_TEXT_SIZE * density
            val baseline = key.bottom - PianoStyle.WHITE_TEXT_BOTTOM * density
            canvas.drawText(note.sharpName, (key.left + key.right) / 2, baseline, text)
        }
        for (note in Note.blackKeys) {
            val key = layout.bounds(note)
            fill.color = if (note in held) PianoStyle.BLACK_PRESSED else PianoStyle.BLACK
            canvas.drawRect(key.left, key.top, key.right, key.bottom, fill)
            text.color = PianoStyle.BLACK_TEXT
            text.textSize = PianoStyle.BLACK_TEXT_SIZE * density
            val centerX = (key.left + key.right) / 2
            canvas.drawText(note.sharpName, centerX, key.bottom - PianoStyle.SHARP_BOTTOM * density, text)
            canvas.drawText(note.flatName ?: "", centerX, key.bottom - PianoStyle.FLAT_BOTTOM * density, text)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val i = event.actionIndex
                heldNotes.set(event.getPointerId(i), layout.keyAt(event.getX(i), event.getY(i)))
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    heldNotes.set(event.getPointerId(i), layout.keyAt(event.getX(i), event.getY(i)))
                }
            }
            MotionEvent.ACTION_POINTER_UP -> heldNotes.release(event.getPointerId(event.actionIndex))
            MotionEvent.ACTION_UP -> {
                heldNotes.releaseAll()
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> heldNotes.releaseAll()
            else -> return false
        }
        update()
        return true
    }

    // Required for accessibility since onTouchEvent is overridden.
    override fun performClick(): Boolean = super.performClick()

    /** Releases every key, e.g. when the app goes to the background. */
    fun releaseAll() {
        heldNotes.releaseAll()
        update()
    }

    private fun update() {
        invalidate()
        val note = heldNotes.sounding
        if (note != sounding) {
            sounding = note
            onNoteChanged(note)
        }
    }
}
