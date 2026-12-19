package com.muffledduck.app

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/**
 * Pipeline test screen: a tone through the Gain plugin, played with a button or a piano keyboard.
 * The audio output is open while the app is visible; notes only fade the tone in and out,
 * so a key press sounds at once.
 * The layout is built in code to keep the project free of extra libraries for now.
 */
class MainActivity : Activity() {
    private lateinit var engine: AudioEngine
    private lateinit var playButton: Button
    private lateinit var toneSlider: Slider
    private lateinit var piano: PianoView
    private var holding = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine = NativeAudioEngine()
        setContentView(buildLayout())
    }

    override fun onStart() {
        super.onStart()
        if (!engine.start()) {
            Toast.makeText(this, R.string.start_failed, Toast.LENGTH_LONG).show()
        }
    }

    override fun onStop() {
        super.onStop()
        piano.releaseAll()
        setHolding(false)
        engine.stop()
    }

    override fun onDestroy() {
        engine.close()
        super.onDestroy()
    }

    private fun buildLayout(): View {
        val density = resources.displayMetrics.density
        val padding = (24 * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(padding, padding, padding, padding)
        }
        // Android 15 draws apps edge to edge: keep content clear of the system bars.
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            view.setPadding(padding + bars.left, padding + bars.top, padding + bars.right, padding + bars.bottom)
            insets
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 28f
        })
        root.addView(TextView(this).apply {
            text = getString(R.string.version_label, BuildConfig.VERSION_NAME)
        })

        playButton = Button(this).apply {
            text = getString(R.string.play)
            setOnClickListener { setHolding(!holding) }
        }
        root.addView(playButton)

        root.addSlider(
            min = -60, max = 12, initial = -12,
            label = { getString(R.string.gain_label, it.toFloat()) },
            onChange = { engine.setGainDb(it.toFloat()) },
        )
        toneSlider = root.addSlider(
            min = 100, max = 2000, initial = 440,
            label = { getString(R.string.tone_label, it) },
            onChange = { engine.setToneHz(it.toFloat()) },
        )

        piano = PianoView(this).apply { onNoteChanged = ::playNote }
        root.addView(piano, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (200 * density).toInt()).apply {
            topMargin = (16 * density).toInt()
        })
        return root
    }

    /** The Play button: holds the tone on until pressed again. */
    private fun setHolding(hold: Boolean) {
        if (hold == holding) return
        holding = hold
        if (hold) engine.noteOn() else engine.noteOff()
        playButton.text = getString(if (hold) R.string.stop else R.string.play)
    }

    /** The piano: a key sounds while it is held; null means every key was released. */
    private fun playNote(note: Note?) {
        if (note == null) {
            engine.noteOff()
            holding = false
            playButton.text = getString(R.string.play)
            return
        }
        // The bar only holds whole hertz: move it first, then send the exact pitch.
        toneSlider.bar.progress = Math.round(note.frequencyHz)
        engine.setToneHz(note.frequencyHz)
        toneSlider.label.text = getString(R.string.note_label, note.label, note.frequencyHz)
        engine.noteOn()
    }

    private fun LinearLayout.addSlider(
        min: Int,
        max: Int,
        initial: Int,
        label: (Int) -> String,
        onChange: (Int) -> Unit,
    ): Slider {
        val text = TextView(context).apply { text = label(initial) }
        val bar = SeekBar(context).apply {
            this.min = min
            this.max = max
            progress = initial
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, value: Int, fromUser: Boolean) {
                    text.text = label(value)
                    onChange(value)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        addView(text)
        addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return Slider(bar, text)
    }

    /** A slider and its label, so a preset can move the bar and show a more precise text. */
    private class Slider(val bar: SeekBar, val label: TextView)
}
