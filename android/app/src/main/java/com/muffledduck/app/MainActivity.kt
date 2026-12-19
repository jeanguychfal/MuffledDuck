package com.muffledduck.app

import android.app.Activity
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/**
 * Pipeline test screen: a tone through the Gain plugin, played with a button or a piano keyboard.
 * The audio output is open while the app is visible; notes only fade the tone in and out,
 * so a key press sounds at once. In landscape only the piano is shown, full screen.
 * Rotating does not recreate the activity (see configChanges in the manifest), so the sound
 * and the slider positions are kept.
 * The layout is built in code to keep the project free of extra libraries for now.
 */
class MainActivity : Activity() {
    private lateinit var engine: AudioEngine
    private lateinit var playButton: Button
    private lateinit var toneSlider: Slider
    private lateinit var piano: PianoView
    private lateinit var root: LinearLayout
    private lateinit var controls: LinearLayout
    private var holding = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine = NativeAudioEngine()
        setContentView(buildLayout())
        applyOrientation(resources.configuration)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOrientation(newConfig)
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
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        // Android 15 draws apps edge to edge: keep content clear of the system bars
        // (and of the display cutout, which is on the side in landscape).
        root.setOnApplyWindowInsetsListener { view, insets ->
            val padding = screenPadding()
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(padding + bars.left, padding + bars.top, padding + bars.right, padding + bars.bottom)
            insets
        }

        // Everything but the piano: hidden in landscape.
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        root.addView(controls, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        controls.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 28f
        })
        controls.addView(TextView(this).apply {
            text = getString(R.string.version_label, BuildConfig.VERSION_NAME)
        })

        playButton = Button(this).apply {
            text = getString(R.string.play)
            setOnClickListener { setHolding(!holding) }
        }
        controls.addView(playButton)

        controls.addSlider(
            min = -60, max = 12, initial = -12,
            label = { getString(R.string.gain_label, it.toFloat()) },
            onChange = { engine.setGainDb(it.toFloat()) },
        )
        toneSlider = controls.addSlider(
            min = 100, max = 2000, initial = 440,
            label = { getString(R.string.tone_label, it) },
            onChange = { engine.setToneHz(it.toFloat()) },
        )

        piano = PianoView(this).apply { onNoteChanged = ::playNote }
        root.addView(piano)
        return root
    }

    private fun isLandscape(config: Configuration = resources.configuration): Boolean =
        config.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun screenPadding(): Int = ((if (isLandscape()) 8 else 24) * resources.displayMetrics.density).toInt()

    /** Portrait: controls above a 200 dp piano. Landscape: the piano alone, filling the screen. */
    private fun applyOrientation(config: Configuration) {
        val landscape = isLandscape(config)
        val density = resources.displayMetrics.density
        controls.visibility = if (landscape) View.GONE else View.VISIBLE
        piano.layoutParams = if (landscape) {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        } else {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (200 * density).toInt()).apply {
                topMargin = (16 * density).toInt()
            }
        }
        setFullScreen(landscape)
        root.requestApplyInsets()
    }

    /** Hides the status and navigation bars; a swipe from the edge shows them for a moment. */
    private fun setFullScreen(fullScreen: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val controller = window.insetsController ?: return
            if (fullScreen) {
                controller.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsets.Type.systemBars())
            } else {
                controller.show(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (fullScreen) {
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            } else {
                View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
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
