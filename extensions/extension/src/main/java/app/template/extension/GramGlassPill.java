package app.template.extension;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import android.graphics.*;
import android.view.*;
import android.widget.*;

/** Píldora superior con liquid glass (preset gram). Requiere Android 13+. */
public final class GramGlassPill extends FrameLayout {
    // liquid_glass_shader.agsl original + borde
    private static final String AGSL =
        "uniform shader img;\n" +
        "\n" +
        "uniform float density;\n" +
        "uniform float2 center;\n" +
        "uniform float2 size;\n" +
        "uniform float4 radius;\n" +
        "uniform float thickness;\n" +
        "uniform float refract_index;\n" +
        "uniform float refract_intensity;\n" +
        "uniform float4 foreground_color_premultiplied;\n" +
        "\n" +
        "half sdfRect(half2 p, half4 r) {\n" +
        "  r.xy = (p.x > 0.0) ? r.xy : r.zw;\n" +
        "  r.x  = (p.y > 0.0) ? r.x  : r.y;\n" +
        "  half2 q = abs(p) - size + r.x;\n" +
        "  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r.x;\n" +
        "}\n" +
        "\n" +
        "half4 srcOver(half4 src, half4 dst) {\n" +
        "    half3 outRGB = (src.rgb + dst.rgb * (1.0 - src.a));\n" +
        "    float outA = src.a + (1.0 - src.a) * dst.a;\n" +
        "    return half4(outRGB, outA);\n" +
        "}\n" +
        "\n" +
        "half4 main(in float2 fragCoord) {\n" +
        "  half2 p = fragCoord - center;\n" +
        "  half sd = sdfRect(p, radius);\n" +
        "  half2 uv = fragCoord;\n" +
        "  if (sd < 0.0) {\n" +
        "    half sdX = sdfRect(p + half2(1.0, 0.0), radius);\n" +
        "    half sdY = sdfRect(p + half2(0.0, 1.0), radius);\n" +
        "\n" +
        "    half n_cos = max(thickness + sd, 0.0) / thickness;\n" +
        "    half n_cos2 = n_cos * n_cos;\n" +
        "    half n_sin = sqrt(1.0 - n_cos2);\n" +
        "    half3 normal = normalize(half3((sdX - sd) * n_cos, (sdY - sd) * n_cos, n_sin));\n" +
        "\n" +
        "    half3 refract_vec = refract(half3(0.0, 0.0, -1.0), normal, 1.0 / refract_index);\n" +
        "    half h = sd < -thickness ? thickness : sqrt(sd * (-2.0 * thickness - sd));\n" +
        "    half refract_length = (h + 8.0 * thickness) / -refract_vec.z;\n" +
        "\n" +
        "    float2 off = float2(refract_vec.xy * refract_length * refract_intensity);\n" +
        "    float lim = 36.0 * density;\n" +
        "    uv += clamp(off, -lim, lim) * smoothstep(0.0, 1.8 * density, float(-sd));\n" +
        "  }\n" +
        "\n" +
        "  half4 c = srcOver(half4(foreground_color_premultiplied), img.eval(uv));\n" +
        "  if (sd < 0.0) {\n" +
        "    float edge = 1.0 - smoothstep(0.0, 1.6, -sd / density);\n" +
        "    c.rgb += edge * (0.085 + 0.10 * abs(p.y) / size.y) * c.a;\n" +
        "  }\n" +
        "  return c;\n" +
        "}\n";

    /** Reflejo borroso bajo el video. EDGE va sobre el propio video y MIRROR rellena la franja. */
    private static final String EDGE_AGSL =
        "uniform shader img;\n" +
        "uniform float width;\n" +
        "uniform float height;\n" +
        "uniform float band;\n" +
        "uniform float len;\n" +
        "uniform float r0;\n" +
        "uniform float r1;\n" +
        "half4 blur(float2 at, float radius) {\n" +
        "  half3 sum = half3(0.0);\n" +
        "  for (int i = 0; i < 32; i++) {\n" +
        "    float a = float(i) * 2.39996;\n" +
        "    float2 q = at + radius * sqrt((float(i) + 0.5) / 32.0) * float2(cos(a), sin(a));\n" +
        "    q.x = clamp(q.x, 0.5, width - 0.5);\n" +
        "    q.y = height - 0.5 - abs(height - 0.5 - q.y);\n" +
        "    sum += img.eval(q).rgb;\n" +
        "  }\n" +
        "  return half4(sum / 32.0, 1.0);\n" +
        "}\n" +
        "half4 main(float2 p) {\n" +
        "  float k = smoothstep(height - band, height - 0.5, p.y);\n" +
        "  if (k <= 0.0) return img.eval(p);\n" +
        "  return blur(p, r0 * k);\n" +
        "}\n";
    private static final String MIRROR_AGSL =
        "uniform shader img;\n" +
        "uniform float width;\n" +
        "uniform float height;\n" +
        "uniform float band;\n" +
        "uniform float len;\n" +
        "uniform float r0;\n" +
        "uniform float r1;\n" +
        "half4 blur(float2 at, float radius) {\n" +
        "  half3 sum = half3(0.0);\n" +
        "  for (int i = 0; i < 32; i++) {\n" +
        "    float a = float(i) * 2.39996;\n" +
        "    float2 q = at + radius * sqrt((float(i) + 0.5) / 32.0) * float2(cos(a), sin(a));\n" +
        "    q.x = clamp(q.x, 0.5, width - 0.5);\n" +
        "    q.y = height - 0.5 - abs(height - 0.5 - q.y);\n" +
        "    sum += img.eval(q).rgb;\n" +
        "  }\n" +
        "  return half4(sum / 32.0, 1.0);\n" +
        "}\n" +
        "half4 main(float2 p) {\n" +
        "  float d = max(p.y - height, 0.0);\n" +
        "  float t = clamp(d / len, 0.0, 1.0);\n" +
        "  half4 c = blur(float2(p.x, height - 0.5 - d), mix(r0, r1, smoothstep(0.0, 0.6, t)));\n" +
        "  c.rgb *= mix(1.0, 0.3, smoothstep(0.0, 1.0, t));\n" +
        "  return c;\n" +
        "}\n";
    /** Alto desenfocado al final del video, y desenfoque en la unión y abajo del todo. */
    private static final float BAND_DP = 56, SEAM_DP = 8, FAR_DP = 24;
    /** Vistas con el borde desenfocado y la altura con la que se calculó. */
    private static final java.util.WeakHashMap<View, Integer> faded = new java.util.WeakHashMap<>();
    private static RuntimeShader mirror;
    /** LIGHTEN sobre la franja negra deja el reflejo tal cual y no tapa textos ni iconos blancos. */
    private static final Paint mirrorPaint = new Paint();
    static { if (android.os.Build.VERSION.SDK_INT >= 29) mirrorPaint.setBlendMode(BlendMode.LIGHTEN); }

    private static final int TOP = 0, BOTTOM = 1, RAIL = 2, SEARCH = 3;
    private static final String TAG = "gram_pill";
    private static final java.util.LinkedHashMap<TextureView, Bitmap> frames = new java.util.LinkedHashMap<>();
    private static String status = "sin intentar";
    /** y en ventana donde termina el feed; debajo está la página siguiente. */
    private static int feedBottom = Integer.MAX_VALUE;
    private static long searched;
    /** Videos y fotos grandes en pantalla, en orden de dibujo. */
    private static final ArrayList<View> media = new ArrayList<>();

    private final float dp = getResources().getDisplayMetrics().density;
    private final RuntimeShader shader = new RuntimeShader(AGSL);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayList<View> targets = new ArrayList<>();
    private final int mode;
    private final Glass glass;
    private final Items items;

    private GramGlassPill(Context c, int mode) {
        super(c);
        this.mode = mode;
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Math.min(v.getWidth(), v.getHeight()) / 2f);
            }
        });
        glass = new Glass(c);
        items = new Items(c);
        addView(glass, new LayoutParams(-1, -1));
        addView(items, new LayoutParams(-1, -1));
        setElevation(8 * dp);
        setVisibility(View.GONE);
    }

    /** Copia cada video y anota las fotos que estén en pantalla. */
    private static void capture(View root) {
        long now = android.os.SystemClock.uptimeMillis();
        boolean stale = now - searched > 250 || media.isEmpty();
        for (View m : media) stale |= !m.isAttachedToWindow();
        if (stale) {
            searched = now;
            media.clear();
            findMedia(root, root.getWidth(), media);
        }
        // Antes de filtrar, para que el video siguiente ya entre desvanecido
        for (View m : media) fadeBottom(m, root);
        // El video siguiente empieza donde termina el feed: no es parte del fondo
        media.removeIf(m -> {
            int[] at = new int[2];
            m.getLocationInWindow(at);
            return at[1] >= feedBottom - 2;
        });
        frames.keySet().retainAll(media);
        for (View m : media) {
            if (!(m instanceof TextureView) || !((TextureView) m).isAvailable()) continue;
            TextureView v = (TextureView) m;
            int w = Math.max(1, v.getWidth() / 4), h = Math.max(1, v.getHeight() / 4);
            Bitmap b = frames.get(v);
            if (b == null || b.getWidth() != w || b.getHeight() != h) {
                b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                frames.put(v, b);
            }
            v.getBitmap(b);
        }
        status = "videos: " + frames.size() + ", medios: " + media.size() + ", desvanecidos: " + faded.size();
    }

    /** Videos que dejan franja negra debajo. Por tamaño, no por posición: vale al deslizar. */
    private static boolean leavesGap(View v, View root) {
        float shown = v.getHeight() * v.getScaleY();
        return v.getWidth() * v.getScaleX() > root.getWidth() * 0.9f
                && shown > root.getHeight() * 0.65f && shown < root.getHeight() * 0.90f;
    }

    private static void blurUniforms(RuntimeShader s, View v, float len) {
        float dp = v.getResources().getDisplayMetrics().density;
        s.setFloatUniform("width", v.getWidth());
        s.setFloatUniform("height", v.getHeight());
        s.setFloatUniform("band", BAND_DP * dp);
        s.setFloatUniform("len", Math.max(1f, len));
        s.setFloatUniform("r0", SEAM_DP * dp);
        s.setFloatUniform("r1", FAR_DP * dp);
    }

    private static void fadeBottom(View v, View root) {
        Integer applied = faded.get(v);
        if (!(v instanceof TextureView) || !leavesGap(v, root)) {
            if (applied != null) {
                v.setRenderEffect(null);
                faded.remove(v);
            }
            return;
        }
        if (applied != null && applied == v.getHeight()) return;
        RuntimeShader edge = new RuntimeShader(EDGE_AGSL);
        blurUniforms(edge, v, 1);
        v.setRenderEffect(RenderEffect.createRuntimeShaderEffect(edge, "img"));
        faded.put(v, v.getHeight());
    }

    /** Borde inferior de la página que contiene el video; se mueve con él al deslizar. */
    private static float pageBottom(View v) {
        float shown = v.getHeight() * v.getScaleY();
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) {
            View page = (View) p;
            if (page.getHeight() > shown + 4) {
                int[] at = new int[2];
                page.getLocationInWindow(at);
                return at[1] + page.getHeight();
            }
        }
        return feedBottom;
    }

    /** Dibuja el reflejo de cada video en las coordenadas del lienzo de la vista "on". */
    private static void drawMirrors(Canvas canvas, View on) {
        View root = on.getRootView();
        int[] me = new int[2], at = new int[2], base = new int[2];
        on.getLocationInWindow(me);
        root.getLocationInWindow(base);
        for (View v : media) {
            Bitmap frame = frames.get(v);
            if (frame == null || !leavesGap(v, root)) continue;
            v.getLocationInWindow(at);
            float end = at[1] + v.getHeight() * v.getScaleY();
            float page = pageBottom(v);
            // En reposo llega hasta abajo (detrás de la barra); al deslizar, hasta su página
            float screen = base[1] + root.getHeight();
            float bottom = page >= feedBottom - 2 ? screen : Math.min(page, screen);
            float len = (bottom - end) / v.getScaleY();
            if (len <= 1) continue;
            BitmapShader source = new BitmapShader(frame, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix size = new Matrix();
            size.setScale(v.getWidth() / (float) frame.getWidth(), v.getHeight() / (float) frame.getHeight());
            source.setLocalMatrix(size);
            source.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            if (mirror == null) mirror = new RuntimeShader(MIRROR_AGSL);
            blurUniforms(mirror, v, len);
            mirror.setInputShader("img", source);
            mirrorPaint.setShader(mirror);
            canvas.save();
            canvas.translate(at[0] - me[0], at[1] - me[1]);
            canvas.scale(v.getScaleX(), v.getScaleY());
            canvas.drawRect(0, v.getHeight(), v.getWidth(), v.getHeight() + len, mirrorPaint);
            canvas.restore();
        }
    }

    private static final class Fade extends View {
        Fade(Context c) { super(c); }

        @Override protected void onDraw(Canvas canvas) {
            drawMirrors(canvas, this);
        }
    }

    private static void findMedia(View v, int screen, ArrayList<View> out) {
        if (!v.isShown() || v.getAlpha() == 0f || v instanceof GramGlassPill || v instanceof Fade) return;
        boolean video = v instanceof TextureView && ((TextureView) v).isAvailable();
        boolean photo = v instanceof ImageView && ((ImageView) v).getDrawable() != null
                && v.getWidth() > screen * 0.7f && v.getHeight() > screen * 0.3f;
        if ((video || photo) && area(v) > 0) out.add(v);
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                findMedia(((ViewGroup) v).getChildAt(i), screen, out);
    }

    private final class Glass extends View {
        Glass(Context c) { super(c); }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            if (w == 0 || h == 0) return;
            float r = Math.min(w, h) / 2f;
            shader.setFloatUniform("density", dp);
            shader.setFloatUniform("center", w / 2f, h / 2f);
            shader.setFloatUniform("size", w / 2f, h / 2f);
            shader.setFloatUniform("radius", r, r, r, r);
            boolean frosted = mode == BOTTOM;
            shader.setFloatUniform("thickness", (frosted ? 11 : 9) * dp);
            shader.setFloatUniform("refract_index", 1.5f);
            shader.setFloatUniform("refract_intensity", frosted ? 0.75f : 0.55f);
            // Arriba: gram sin blur. Abajo: gris esmerilado como las referencias
            float a = frosted ? 0.40f : 0.45f;
            float gray = (frosted ? 32f : 30f) / 255f * a;
            shader.setFloatUniform("foreground_color_premultiplied", gray, gray, gray, a);
            ColorMatrix saturation = new ColorMatrix();
            saturation.setSaturation(frosted ? 1.2f : 1.5f);
            RenderEffect backdrop = RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(saturation));
            if (frosted) backdrop = RenderEffect.createChainEffect(
                    RenderEffect.createBlurEffect(10 * dp, 10 * dp, Shader.TileMode.CLAMP), backdrop);
            setRenderEffect(RenderEffect.createChainEffect(
                    RenderEffect.createRuntimeShaderEffect(shader, "img"), backdrop));
        }

        @Override protected void onDraw(Canvas canvas) {
            if (media.isEmpty()) {
                canvas.drawColor(0x661E1E1E);
                return;
            }
            // Cada video o foto en su posición real; debajo su reflejo; el resto negro
            canvas.drawColor(Color.BLACK);
            int[] me = new int[2], src = new int[2];
            getLocationInWindow(me);
            canvas.save();
            // Nada de lo que asome por debajo del feed (video siguiente al deslizar)
            if (feedBottom != Integer.MAX_VALUE) canvas.clipRect(0, -getHeight(), getWidth(), feedBottom - me[1]);
            for (View v : media) {
                v.getLocationInWindow(src);
                canvas.save();
                canvas.translate(src[0] - me[0], src[1] - me[1]);
                canvas.scale(v.getScaleX(), v.getScaleY());
                Bitmap frame = frames.get(v);
                if (frame != null) canvas.drawBitmap(frame, null, new RectF(0, 0, v.getWidth(), v.getHeight()), null);
                else if (v instanceof ImageView) v.draw(canvas);
                canvas.restore();
            }
            canvas.restore();
            drawMirrors(canvas, this);
        }
    }

    /** Dibuja el contenido: texto arriba; iconos originales abajo y a la derecha. */
    private final class Items extends View {
        Items(Context c) { super(c); }

        @Override protected void onDraw(Canvas canvas) {
            int n = targets.size();
            float pad = mode == BOTTOM ? 3 * dp : 0;
            float cell = (getWidth() - 2 * pad) / Math.max(1, n);
            int[] me = new int[2], at = new int[2];
            getLocationInWindow(me);
            for (int i = 0; i < n; i++) {
                View v = targets.get(i);
                if (mode <= BOTTOM && selected(v)) {
                    paint.setColor(mode == BOTTOM ? 0x30FFFFFF : 0x40FFFFFF);
                    float x = mode == BOTTOM ? 0 : 3 * dp, y = mode == BOTTOM ? 2.5f * dp : 3 * dp;
                    canvas.drawRoundRect(pad + i * cell + x, y, pad + (i + 1) * cell - x, getHeight() - y,
                            getHeight(), getHeight(), paint);
                }
                if (mode == TOP) {
                    paint.setColor(selected(v) ? Color.WHITE : 0xCCFFFFFF);
                    paint.setTextAlign(Paint.Align.CENTER);
                    paint.setTextSize(14 * dp);
                    paint.setFakeBoldText(selected(v));
                    String text = label(v);
                    float max = cell - 8 * dp;
                    if (paint.measureText(text) > max) paint.setTextSize(14 * dp * max / paint.measureText(text));
                    canvas.drawText(text, (i + 0.5f) * cell,
                            getHeight() / 2f - (paint.ascent() + paint.descent()) / 2, paint);
                } else {
                    canvas.save();
                    if (mode == BOTTOM) {
                        float k = Math.min(1f, Math.min(cell / v.getWidth(), getHeight() / (float) v.getHeight()));
                        canvas.translate(pad + (i + 0.5f) * cell - v.getWidth() * k / 2,
                                (getHeight() - v.getHeight() * k) / 2);
                        canvas.scale(k, k);
                    } else {
                        v.getLocationInWindow(at);
                        canvas.translate(at[0] - me[0], at[1] - me[1]);
                    }
                    v.draw(canvas);
                    canvas.restore();
                }
            }
            glass.invalidate();
            postInvalidateDelayed(50);
        }

        private long down;

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (targets.isEmpty()) return false;
            if (e.getAction() == MotionEvent.ACTION_DOWN) down = e.getEventTime();
            if (e.getAction() != MotionEvent.ACTION_UP) return true;
            if (mode == TOP && e.getEventTime() - down > 700) {
                StringBuilder out = new StringBuilder("Video:\n");
                report(getRootView(), out);
                out.append("copia: ").append(status).append("\nAbajo:\n");
                View r = getRootView();
                dump(r, r, false, out);
                out.append("Derecha:\n");
                dump(r, r, true, out);
                ((android.content.ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE))
                        .setPrimaryClip(android.content.ClipData.newPlainText("glass", out));
                new android.app.AlertDialog.Builder(getContext()).setMessage(out).show();
                return true;
            }
            if (mode == SEARCH) {
                click(targets.get(0));
            } else {
                float pad = mode == BOTTOM ? 3 * dp : 0;
                int i = (int) ((e.getX() - pad) / ((getWidth() - 2 * pad) / targets.size()));
                click(targets.get(Math.max(0, Math.min(i, targets.size() - 1))));
            }
            return true;
        }
    }

    private void show(ArrayList<View> now) {
        for (View old : targets) if (mode != TOP && !now.contains(old)) old.setAlpha(1f);
        targets.clear();
        targets.addAll(now);
        if (mode != TOP) for (View v : now) v.setAlpha(0f);
        setVisibility(now.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static boolean selected(View v) {
        if (v.isSelected()) return true;
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                if (selected(((ViewGroup) v).getChildAt(i))) return true;
        return false;
    }

    private static String label(View v) {
        CharSequence c = v instanceof TextView ? ((TextView) v).getText() : v.getContentDescription();
        return c == null ? "" : c.toString().trim();
    }

    private static int area(View v) {
        Rect r = new Rect();
        return v.getGlobalVisibleRect(r) ? r.width() * r.height() : 0;
    }

    /** Diagnóstico: mantener presionada la píldora de arriba. */
    private static void report(View v, StringBuilder out) {
        if (v instanceof TextureView || v instanceof SurfaceView)
            out.append(v.getClass().getSimpleName())
               .append(v instanceof TextureView ? " [T] " : " [S] ")
               .append(v.getWidth()).append('x').append(v.getHeight())
               .append(v.isShown() ? " visible " : " oculto ")
               .append('\n');
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                report(((ViewGroup) v).getChildAt(i), out);
    }

    /** Diagnóstico: vistas de la zona inferior o de la columna derecha. */
    private static void dump(View v, View root, boolean right, StringBuilder out) {
        if (!v.isShown() || v instanceof GramGlassPill || out.length() > 12000) return;
        int[] at = new int[2];
        v.getLocationInWindow(at);
        boolean zone = right
                ? at[0] > root.getWidth() * 0.78f && at[1] > root.getHeight() * 0.35f
                        && at[1] < root.getHeight() * 0.88f
                : at[1] > root.getHeight() * 0.78f && v.getWidth() > root.getWidth() * 0.8f;
        if (zone && area(v) > 0)
            out.append(v.getClass().getName()).append(' ').append(v.getWidth()).append('x').append(v.getHeight())
               .append(" y=").append(at[1]).append(v.getBackground() == null ? "" : " fondo")
               .append(right ? " '" + label(v) + "'" : "").append('\n');
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                dump(((ViewGroup) v).getChildAt(i), root, right, out);
    }

    private static boolean isInPill(View v) {
        for (ViewParent p = v.getParent(); p != null; p = p.getParent())
            if (p instanceof GramGlassPill) return true;
        return false;
    }

    private static View find(View root, boolean top, String... names) {
        ArrayList<View> found = new ArrayList<>();
        for (String n : names)
            root.findViewsWithText(found, n, View.FIND_VIEWS_WITH_TEXT | View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        int[] at = new int[2];
        for (View v : found) {
            v.getLocationInWindow(at);
            boolean zone = top ? at[1] < root.getHeight() / 5 : at[1] > root.getHeight() * 4 / 5;
            if (zone && v.isShown() && area(v) > 0 && !isInPill(v)) return v;
        }
        return null;
    }

    private static ViewGroup common(View a, View b) {
        if (a == null || b == null) return null;
        for (ViewParent p = a.getParent(); p instanceof ViewGroup; p = p.getParent())
            for (ViewParent q = b.getParent(); q != null; q = q.getParent())
                if (p == q) return (ViewGroup) p;
        return null;
    }

    private static void collect(View v, ArrayList<View> out) {
        if (!v.isShown()) return;
        if (v instanceof ViewGroup) {
            int before = out.size();
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                collect(((ViewGroup) v).getChildAt(i), out);
            if (before == out.size() && !label(v).isEmpty() && area(v) > 0) out.add(v);
        } else if (area(v) > 0 && !label(v).isEmpty() && !label(v).matches("[0-9+]+")) {
            out.add(v);
        }
    }

    private static boolean clickDeep(View v) {
        if (v.isClickable() && v.performClick()) return true;
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                if (clickDeep(((ViewGroup) v).getChildAt(i))) return true;
        return false;
    }

    private static void click(View v) {
        while (v != null && !v.performClick())
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
    }

    private static void sortBy(ArrayList<View> list, int axis) {
        list.sort((a, b) -> {
            int[] x = new int[2], y = new int[2];
            a.getLocationInWindow(x);
            b.getLocationInWindow(y);
            return x[axis] - y[axis];
        });
    }

    private static void update(ViewGroup root, GramGlassPill top, GramGlassPill bottom,
            GramGlassPill search) {
        float d = root.getResources().getDisplayMetrics().density;
        ArrayList<View> tabs = new ArrayList<>();
        ViewGroup strip = common(find(root, true, "Para ti", "For You"), find(root, true, "Siguiendo", "Following"));
        if (strip != null) collect(strip, tabs);
        sortBy(tabs, 0);
        if (tabs.size() < 2 || tabs.size() > 7) tabs.clear();
        else strip.setAlpha(0f);
        top.show(tabs);

        ArrayList<View> cells = new ArrayList<>();
        ViewGroup bar = common(find(root, false, "Inicio", "Home"), find(root, false, "Perfil", "Profile"));
        while (bar != null) {
            cells.clear();
            ViewGroup only = null;
            for (int i = 0; i < bar.getChildCount(); i++) {
                View child = bar.getChildAt(i);
                if (child.isShown() && child.getWidth() > 0 && child.getHeight() > 0) {
                    cells.add(child);
                    if (child instanceof ViewGroup && child.getWidth() > root.getWidth() * 0.8f)
                        only = (ViewGroup) child;
                }
            }
            if (cells.size() >= 4 || only == null) break;
            bar = only;
        }
        sortBy(cells, 0);
        if (cells.size() < 4 || cells.size() > 6) cells.clear();
        if (!cells.isEmpty()) {
            int[] cell = new int[2], base = new int[2];
            cells.get(0).getLocationInWindow(cell);
            root.getLocationInWindow(base);
            setBounds(bottom, (int) (13 * d), cell[1] - base[1] - (int) (4 * d),
                    root.getWidth() - (int) (26 * d), (int) (50 * d));
        }
        bottom.show(cells);
        feedBottom = Integer.MAX_VALUE;
        if (!cells.isEmpty()) {
            int[] edge = new int[2];
            cells.get(0).getLocationInWindow(edge);
            feedBottom = edge[1];
        }
        if (!cells.isEmpty())
            for (View v = bar; v != null && v.getHeight() < root.getHeight() / 5;
                    v = v.getParent() instanceof View ? (View) v.getParent() : null)
                if (v.getBackground() != null) v.getBackground().mutate().setAlpha(0);

        View lupa = find(root, true, "Buscar", "Search");
        ArrayList<View> found = new ArrayList<>();
        if (lupa != null) {
            found.add(lupa);
            place(search, lupa, root, (int) (44 * d), (int) (44 * d));
        }
        search.show(found);
    }

    private static void place(View glass, View over, View root, int w, int h) {
        int[] at = new int[2], base = new int[2];
        over.getLocationInWindow(at);
        root.getLocationInWindow(base);
        int left = at[0] - base[0] + (over.getWidth() - w) / 2;
        int top = at[1] - base[1] + (over.getHeight() - h) / 2;
        setBounds(glass, left, top, w, h);
    }

    private static void setBounds(View glass, int left, int top, int w, int h) {
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) glass.getLayoutParams();
        if (p.gravity != (Gravity.TOP | Gravity.LEFT) || p.leftMargin != left || p.topMargin != top
                || p.width != w || p.height != h) {
            p.gravity = Gravity.TOP | Gravity.LEFT;
            p.bottomMargin = 0;
            p.rightMargin = 0;
            p.width = w;
            p.height = h;
            p.leftMargin = left;
            p.topMargin = top;
            glass.setLayoutParams(p);
        }
    }

    /** Lo llama el parche desde MainActivity.onResume. */
    public static void start(Activity activity) {
        if (android.os.Build.VERSION.SDK_INT < 33) return;
        ViewGroup root = (ViewGroup) activity.getWindow().getDecorView();
        if (root.findViewWithTag(TAG) != null) return;
        float d = root.getResources().getDisplayMetrics().density;
        GramGlassPill top = new GramGlassPill(activity, TOP), bottom = new GramGlassPill(activity, BOTTOM),
                search = new GramGlassPill(activity, SEARCH);
        top.setTag(TAG);
        FrameLayout.LayoutParams t = new FrameLayout.LayoutParams(-1, (int) (44 * d), Gravity.TOP);
        t.setMargins((int) (10 * d), (int) (30 * d), (int) (58 * d), 0);
        root.addView(top, t);
        FrameLayout.LayoutParams b = new FrameLayout.LayoutParams(-1, (int) (58 * d), Gravity.BOTTOM);
        b.setMargins((int) (18 * d), 0, (int) (18 * d), (int) (18 * d));
        root.addView(bottom, b);
        root.addView(search, new FrameLayout.LayoutParams((int) (44 * d), (int) (44 * d), Gravity.TOP | Gravity.LEFT));
        final Fade fade = new Fade(activity);
        root.addView(fade, 1, new FrameLayout.LayoutParams(-1, -1));
        final long[] last = new long[1];
        root.getViewTreeObserver().addOnPreDrawListener(() -> {
            long now = 0;
            int[] at = new int[2];
            for (View m : media) {
                m.getLocationInWindow(at);
                now = now * 31 + at[1] * 8191L + (long) (m.getHeight() * m.getScaleY());
            }
            if (now != last[0]) {
                last[0] = now;
                fade.invalidate();
                top.glass.invalidate();
                bottom.glass.invalidate();
                search.glass.invalidate();
            }
            return true;
        });
        root.post(new Runnable() {
            @Override public void run() {
                update(root, top, bottom, search);
                root.postDelayed(this, 250);
            }
        });
        root.post(new Runnable() {
            @Override public void run() {
                if (top.isShown() || bottom.isShown()) {
                    capture(root);
                } else {
                    media.clear();
                }
                fade.invalidate();
                root.postDelayed(this, 50);
            }
        });
    }
}
