package fr.roadly.core.map

import android.animation.ValueAnimator
import android.view.animation.AccelerateDecelerateInterpolator
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory.lineGradient
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity

/** Un seul passage le long du trajet sélectionné, sans reconstruire la géométrie à chaque image. */
internal class RouteSweep {
    private var animator: ValueAnimator? = null
    private var layer: LineLayer? = null

    fun cancel() {
        animator?.cancel()
        animator = null
        layer?.setProperties(lineOpacity(0f))
        layer = null
    }

    fun play(target: LineLayer) {
        cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) return
        layer = target
        val gate = FrameGate(FrameGate.intervalFor(30))
        val clear = rgba(255, 255, 255, 0)
        val bright = rgba(255, 255, 255, 0.94)
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1450L
            startDelay = 160L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animation ->
                val t = animation.animatedFraction
                if (!gate.pass(animation.currentPlayTime, last = t >= 1f)) return@addUpdateListener
                val head = t * 1.24f - 0.05f
                target.setProperties(
                    lineGradient(interpolate(linear(), lineProgress(),
                        stop(head - 0.18f, clear), stop(head, bright), stop(head + 0.04f, clear))),
                    lineOpacity(if (t >= 1f) 0f else 1f),
                )
            }
            start()
        }
    }
}
