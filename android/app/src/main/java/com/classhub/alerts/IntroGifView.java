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
    private static final long HOLD_MS = 350L;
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

    IntroGifView(Context context, int gifRes, Listener listener) {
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
        startedAt = SystemClock.uptimeMillis();

        setBackgroundColor(BACKGROUND);
        // Movie draws through the software canvas.
        setLayerType(LAYER_TYPE_SOFTWARE, null);

        if (movie == null) {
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

        float scale = Math.min(getWidth() / (float) movie.width(),
                getHeight() / (float) movie.height());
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
        listener.onIntroFinished();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }
}
