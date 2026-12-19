package com.muffledduck.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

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
        strokeWidth = 1.5f * density
        color = Color.BLACK
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    init {
        contentDescription = context.getString(R.string.piano_description)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layout = PianoLayout(w.toFloat(), h.toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        val held = heldNotes.held
        for (note in Note.whiteKeys) {
            val key = layout.bounds(note)
            fill.color = if (note in held) PRESSED_WHITE else Color.WHITE
            canvas.drawRect(key.left, key.top, key.right, key.bottom, fill)
            canvas.drawRect(key.left, key.top, key.right, key.bottom, border)
            text.color = Color.BLACK
            text.textSize = 18f * density
            canvas.drawText(note.sharpName, (key.left + key.right) / 2, key.bottom - 12f * density, text)
        }
        for (note in Note.blackKeys) {
            val key = layout.bounds(note)
            fill.color = if (note in held) PRESSED_BLACK else Color.rgb(20, 20, 20)
            canvas.drawRect(key.left, key.top, key.right, key.bottom, fill)
            text.color = Color.WHITE
            text.textSize = 12f * density
            val centerX = (key.left + key.right) / 2
            canvas.drawText(note.sharpName, centerX, key.bottom - 22f * density, text)
            canvas.drawText(note.flatName ?: "", centerX, key.bottom - 8f * density, text)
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

    private companion object {
        val PRESSED_WHITE = Color.rgb(170, 205, 255)
        val PRESSED_BLACK = Color.rgb(40, 90, 170)
    }
}
