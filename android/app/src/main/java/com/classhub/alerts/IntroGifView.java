package com.classhub.alerts;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Movie;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

/**
 * Draws the ClassHub opening animation frame by frame.
 *
 * <p>It decodes the bundled GIF with {@link Movie} instead of using a video
 * player, so the logo reveal works even on phones whose video surface stays
 * black inside the app.</p>
 */
final class IntroGifView extends View {
    interface Listener {
        void onIntroFinished();
    }

    private static final long FRAME_MS = 16L;
    private static final long HOLD_MS = 500L;
    private static final int BACKGROUND = Color.rgb(1, 0, 6);

    private final Movie movie;
    private final long durationMs;
    private final long startedAt;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean finished;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (finished) return;
            if (SystemClock.uptimeMillis() - startedAt >= durationMs + HOLD_MS) {
                finish();
                return;
            }
            invalidate();
            handler.postDelayed(this, FRAME_MS);
        }
    };

    /** Plays the animation from the start and reports when it ends. */
    IntroGifView(Context context, int gifRes, Listener listener) {
        this(context, gifRes, listener, false);
    }

    /**
     * Draws the animation frozen on its final frame. The loading screen uses
     * this so the logo keeps the exact same size and position as the intro
     * instead of handing over to a separate image.
     */
    IntroGifView(Context context, int gifRes) {
        this(context, gifRes, null, true);
    }

    private IntroGifView(Context context, int gifRes, Listener listener, boolean holdFinal) {
        super(context);
        this.listener = listener;

        Movie decoded = null;
        try {
            decoded = Movie.decodeStream(context.getResources().openRawResource(gifRes));
        } catch (Exception ignored) {
            // The caller has a fallback timer so the app still opens.
        }
        movie = decoded;
        durationMs = movie != null && movie.duration() > 0 ? movie.duration() : 3000L;
        startedAt = holdFinal
                ? SystemClock.uptimeMillis() - durationMs
                : SystemClock.uptimeMillis();

        setBackgroundColor(BACKGROUND);
        // Movie draws through the software canvas.
        setLayerType(LAYER_TYPE_SOFTWARE, null);

        if (holdFinal) {
            finished = true;
        } else if (movie == null) {
            handler.post(this::finish);
        } else {
            handler.post(tick);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(BACKGROUND);
        if (movie == null) return;

        long elapsed = SystemClock.uptimeMillis() - startedAt;
        movie.setTime((int) Math.min(elapsed, durationMs));

        // Match the old splash image exactly: ImageView CENTER_INSIDE keeps
        // the GIF at its native pixel size instead of stretching it to fill
        // the screen width. Centre it on the black background.
        float scale = Math.min(1f, Math.min(getWidth() / (float) movie.width(),
                getHeight() / (float) movie.height()));
        float left = (getWidth() - movie.width() * scale) / 2f;
        float top = (getHeight() - movie.height() * scale) / 2f;
        canvas.save();
        canvas.translate(left, top);
        canvas.scale(scale, scale);
        movie.draw(canvas, 0, 0);
        canvas.restore();
    }

    void stop() {
        finished = true;
        handler.removeCallbacksAndMessages(null);
    }

    private void finish() {
        if (finished) return;
        finished = true;
        handler.removeCallbacksAndMessages(null);
        if (listener != null) listener.onIntroFinished();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }
}
