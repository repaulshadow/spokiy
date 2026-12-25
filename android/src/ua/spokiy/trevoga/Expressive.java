package ua.spokiy.trevoga;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.TextView;

/**
 * Прийоми Material 3 Expressive без бібліотек (програма працює на старих Android і збирається без AndroidX):
 * форма як сигнал стану, «пружні» натискання, згруповані списки, підкреслена типографіка.
 */
final class Expressive {
    private Expressive() { }

    // ---------------- типографіка ----------------

    /** Підкреслений заголовок (emphasized): важчий шрифт і трохи щільніші літери. */
    static void emphasize(TextView t, int weight) {
        Typeface tf = Build.VERSION.SDK_INT >= 28 ? Typeface.create(Typeface.DEFAULT, weight, false)
                : Typeface.create(weight >= 700 ? "sans-serif-black" : "sans-serif-medium", Typeface.NORMAL);
        t.setTypeface(tf);
        t.setLetterSpacing(weight >= 700 ? -0.015f : 0f);
    }

    // ---------------- натискання: форма «стискається» і пружно повертається ----------------

    /** Під час натискання кути стають меншими, а кнопка трохи стискається; після — пружно повертається. */
    static void pressMorph(final View v, final float rest, final float pressed, final GradientDrawable... shapes) {
        v.setOnTouchListener(new View.OnTouchListener() {
            ValueAnimator anim;
            float cur = rest;

            public boolean onTouch(View view, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) go(pressed, 0.97f, false);
                else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) go(rest, 1f, true);
                return false;   // натискання обробляє сама кнопка
            }

            void go(float to, float scale, boolean spring) {
                if (anim != null) anim.cancel();
                anim = ValueAnimator.ofFloat(cur, to);
                anim.setDuration(spring ? 420 : 120);
                anim.setInterpolator(spring ? new OvershootInterpolator(2.2f) : new DecelerateInterpolator());
                anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    public void onAnimationUpdate(ValueAnimator va) {
                        cur = Math.max(0f, (Float) va.getAnimatedValue());
                        for (GradientDrawable g : shapes) if (g != null) g.setCornerRadius(cur);
                    }
                });
                anim.start();
                v.animate().scaleX(scale).scaleY(scale).setDuration(spring ? 420 : 120)
                        .setInterpolator(spring ? new OvershootInterpolator(2.2f) : new DecelerateInterpolator()).start();
            }
        });
    }

    /** Плавна зміна кутів (наприклад, картка статусу: спокійно — м'якша форма, тривога — щільніша). */
    static void morphRadius(final GradientDrawable g, float from, float to) {
        if (from == to) { g.setCornerRadius(to); return; }
        ValueAnimator va = ValueAnimator.ofFloat(from, to);
        va.setDuration(520);
        va.setInterpolator(new OvershootInterpolator(1.4f));
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator a) { g.setCornerRadius(Math.max(0f, (Float) a.getAnimatedValue())); }
        });
        va.start();
    }

    // ---------------- згруповані списки (segmented list) ----------------

    /**
     * Елементи групи — окремі «плитки» з проміжком 2 dp: у крайніх зовнішні кути великі, між сусідами — маленькі.
     * Приховані елементи не враховуються.
     */
    static void shapeGroup(ViewGroup group, int color, float outer, float inner) {
        java.util.List<View> items = new java.util.ArrayList<View>();
        for (int i = 0; i < group.getChildCount(); i++) {
            View c = group.getChildAt(i);
            if ("item".equals(c.getTag()) && c.getVisibility() != View.GONE) items.add(c);
        }
        for (int i = 0; i < items.size(); i++) {
            float top = i == 0 ? outer : inner, bottom = i == items.size() - 1 ? outer : inner;
            GradientDrawable g = new GradientDrawable();
            g.setColor(color);
            g.setCornerRadii(new float[]{top, top, top, top, bottom, bottom, bottom, bottom});
            items.get(i).setBackground(g);
            ViewGroup.LayoutParams lp = items.get(i).getLayoutParams();
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ((ViewGroup.MarginLayoutParams) lp).topMargin = i == 0 ? 0 : Math.round(inner / 2f);
                items.get(i).setLayoutParams(lp);
            }
        }
    }

    // ---------------- форма-значок стану (м'яке «печиво» ↔ «спалах») ----------------

    /**
     * Фігура з бібліотеки форм Material 3 Expressive, намальована кодом: спокійно — «печиво» (9 м'яких хвиль),
     * тривога — «спалах» (12 гострих променів). Між ними — плавна зміна форми; під час тривоги повільно обертається.
     */
    static final class ShapeBadge extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private float t;          // 0 — печиво, 1 — спалах
        private float angle;
        private ValueAnimator morph, spin;
        private final View host;

        ShapeBadge(View host, int color) { this.host = host; paint.setColor(color); }

        void setColor(int c) { paint.setColor(c); invalidateSelf(); }

        void setAlert(boolean alert) {
            float to = alert ? 1f : 0f;
            if (morph != null) morph.cancel();
            if (Math.abs(to - t) > 0.001f) {
                morph = ValueAnimator.ofFloat(t, to);
                morph.setDuration(650);
                morph.setInterpolator(new OvershootInterpolator(1.1f));
                morph.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    public void onAnimationUpdate(ValueAnimator a) { t = (Float) a.getAnimatedValue(); invalidateSelf(); }
                });
                morph.start();
            }
            if (alert && spin == null) {
                spin = ValueAnimator.ofFloat(0f, 360f);
                spin.setDuration(14000);
                spin.setRepeatCount(ValueAnimator.INFINITE);
                spin.setInterpolator(null);
                spin.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    public void onAnimationUpdate(ValueAnimator a) {
                        if (!host.isShown()) return;
                        angle = (Float) a.getAnimatedValue(); invalidateSelf();
                    }
                });
                spin.start();
            } else if (!alert && spin != null) {
                spin.cancel(); spin = null;
            }
        }

        void stop() { if (spin != null) { spin.cancel(); spin = null; } }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            float cx = b.exactCenterX(), cy = b.exactCenterY(), R = Math.min(b.width(), b.height()) / 2f;
            path.reset();
            int steps = 180;
            double rot = Math.toRadians(angle);
            for (int i = 0; i <= steps; i++) {
                double th = 2 * Math.PI * i / steps;
                double cookie = 0.085 * (1 + Math.cos(9 * th)) / 2;                    // м'які хвилі
                double burst = 0.20 * Math.pow((1 + Math.cos(12 * th)) / 2, 2.2);     // гострі промені
                double r = R * (1 - ((1 - t) * (0.085 - cookie) + t * (0.20 - burst)));
                float x = (float) (cx + r * Math.cos(th + rot)), y = (float) (cy + r * Math.sin(th + rot));
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            path.close();
            c.drawPath(path, paint);
        }

        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
