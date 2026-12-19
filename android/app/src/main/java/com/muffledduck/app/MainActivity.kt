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
 * Pipeline test screen: plays a test tone through the Gain plugin.
 * The layout is built in code to keep the project free of extra libraries for now.
 */
class MainActivity : Activity() {
    private lateinit var engine: AudioEngine
    private var playing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine = NativeAudioEngine()
        setContentView(buildLayout())
    }

    override fun onStop() {
        super.onStop()
        setPlaying(false, findViewById(R.id.play_button))
    }

    override fun onDestroy() {
        engine.close()
        super.onDestroy()
    }

    private fun buildLayout(): View {
        val padding = (24 * resources.displayMetrics.density).toInt()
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

        val playButton = Button(this).apply {
            id = R.id.play_button
            text = getString(R.string.play)
            setOnClickListener { setPlaying(!playing, this) }
        }
        root.addView(playButton)

        root.addSlider(
            min = -60, max = 12, initial = -12,
            label = { getString(R.string.gain_label, it.toFloat()) },
            onChange = { engine.setGainDb(it.toFloat()) },
        )
        val toneSlider = root.addSlider(
            min = 100, max = 2000, initial = 440,
            label = { getString(R.string.tone_label, it) },
            onChange = { engine.setToneHz(it.toFloat()) },
        )
        root.addNoteButtons(toneSlider)
        return root
    }

    private fun setPlaying(play: Boolean, button: Button?) {
        if (play == playing) return
        if (play) {
            if (!engine.start()) {
                Toast.makeText(this, R.string.start_failed, Toast.LENGTH_LONG).show()
                return
            }
        } else {
            engine.stop()
        }
        playing = play
        button?.text = getString(if (playing) R.string.stop else R.string.play)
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

    /** One row of C D E F G A B buttons; a press sets the tone to that note's exact pitch. */
    private fun LinearLayout.addNoteButtons(toneSlider: Slider) {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (note in Note.entries) {
            val button = Button(context).apply {
                text = note.name
                minWidth = 0
                minimumWidth = 0
                setOnClickListener {
                    // The bar only holds whole hertz: move it first, then send the exact pitch.
                    toneSlider.bar.progress = Math.round(note.frequencyHz)
                    engine.setToneHz(note.frequencyHz)
                    toneSlider.label.text = getString(R.string.note_label, note.label, note.frequencyHz)
                }
            }
            row.addView(button, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
}
