package app.template.extension;

import android.app.Activity;
import android.content.Context;
import java.util.ArrayList;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.view.*;
import android.widget.*;

/** Liquid glass nativo sobre las vistas de TikTok. Requiere Android 13+. */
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
        "    float top = clamp(sdfRect(p - half2(0.0, 1.2 * density), radius) + 0.5, 0.0, 1.0);\n" +
        "    float bottom = clamp(sdfRect(p + half2(0.0, 0.75 * density), radius) + 0.5, 0.0, 1.0);\n" +
        "    c.rgb = mix(c.rgb, half3(c.a), top * 0.085);\n" +
        "    c.rgb = mix(c.rgb, half3(c.a), bottom * 0.042);\n" +
        "    float t = clamp(p.y / size.y * 0.5 + 0.5, 0.0, 1.0);\n" +
        "    float g = t < 0.25 ? mix(0.065, 0.02, t / 0.25)\n" +
        "        : t < 0.45 ? mix(0.02, 0.0, (t - 0.25) / 0.2)\n" +
        "        : t < 0.55 ? 0.0\n" +
        "        : t < 0.78 ? mix(0.0, 0.015, (t - 0.55) / 0.23)\n" +
        "        : mix(0.015, 0.038, (t - 0.78) / 0.22);\n" +
        "    float ring = clamp(0.85 * density + float(sd) + 0.5, 0.0, 1.0);\n" +
        "    c.rgb = mix(c.rgb, half3(c.a), ring * g);\n" +
        "  }\n" +
        "  return c;\n" +
        "}\n";

    private static final int NAV_ID = 0x7f0a4d94, DIVIDER_ID = 0x7f0a0e8d;
    private static final float LIFT_DP = 6;
    private static final java.util.regex.Pattern COMMENT = java.util.regex.Pattern.compile(
            "add comment|agregar (un )?comentario|añadir (un )?comentario", 66);
    private static final java.util.regex.Pattern RELATED = java.util.regex.Pattern.compile(
            "find related|buscar contenido", 66);
    private static final String VERSION = "v35";
    private static final int TITLE_ID = 0x7f0a789d;
    private static final int SEARCH_ID = 0x7f0a3665, NAME_ID = 0x7f0a8835;
    private static final int TOP = 0, SEARCH = 1, LIVE = 2, BACK = 3;
    private static final String TAG = "gram_pill";
    /** Videos y fotos grandes: se dibujan directo desde la GPU, sin copiarlos a memoria. */
    private static final ArrayList<View> media = new ArrayList<>();
    private static boolean sheet;
    private static int feedBottom = Integer.MAX_VALUE;
    private static View liveIcon;
    private static NavSkin skin;
    private static SeekBar seek;

    /** Alto de la transición sobre el video y distancia en la que termina de oscurecer. */
    private static final float BAND_DP = 40, SPAN_DP = 170, BLUR_DP = 34;
    /** El relleno va desenfocado, así que basta con 1/16 de los píxeles. */
    private static final int SHRINK = 4;
    private static final ArrayList<Fill> fills = new ArrayList<>();
    /** El final del video: una copia desenfocada en vivo que aparece poco a poco y se oscurece. */
    private static final String FILL_AGSL =
        "uniform shader img;\n" +
        "uniform float solid;\n" +
        "uniform float dark;\n" +
        "half4 main(float2 p) {\n" +
        "  float a = smoothstep(0.0, solid, p.y);\n" +
        "  float k = mix(0.95, 0.5, smoothstep(0.0, dark, p.y));\n" +
        "  half n = (fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453) - 0.5) / 255.0;\n" +
        "  half3 src = img.eval(p).rgb;\n" +
        "  half grey = dot(src, half3(0.299, 0.587, 0.114));\n" +
        "  half3 c = mix(half3(grey), src, 0.7) * mix(1.0, k, a) + n;\n" +
        "  return half4(c * a, a);\n" +
        "}\n";

    private static void drawMedia(Canvas canvas, View v) {
        canvas.save();
        canvas.scale(v.getScaleX(), v.getScaleY());
        v.draw(canvas);
        canvas.restore();
    }

    /** Vive en el overlay del contenedor del video: se mueve con él y queda debajo de la interfaz. */
    private static final class Fill extends Drawable {
        final View video;
        final ViewGroup host;
        final RenderNode node = new RenderNode("gram_fill");
        private final RuntimeShader shader = new RuntimeShader(FILL_AGSL);
        private final Paint black = new Paint();
        float from, stop;
        boolean ready;

        Fill(View video) {
            this.video = video;
            host = (ViewGroup) video.getParent();
            float dp = video.getResources().getDisplayMetrics().density;
            shader.setFloatUniform("solid", BAND_DP * dp / SHRINK);
            shader.setFloatUniform("dark", SPAN_DP * dp / SHRINK);
            node.setRenderEffect(RenderEffect.createChainEffect(
                    RenderEffect.createRuntimeShaderEffect(shader, "img"),
                    RenderEffect.createBlurEffect(BLUR_DP * dp / SHRINK, BLUR_DP * dp / SHRINK, Shader.TileMode.CLAMP)));
            host.getOverlay().add(this);
        }

        private long key, stamp;

        void record(View root) {
            float dp = video.getResources().getDisplayMetrics().density, scale = Math.max(0.1f, video.getScaleY());
            int w = video.getWidth(), h = video.getHeight();
            View page = video;
            while (page.getParent() instanceof View && page.getHeight() < root.getHeight() * 0.85f)
                page = (View) page.getParent();
            float top = spot(video, page, null)[1] + video.getPivotY() * (1 - scale);
            float shown = h * scale;
            // Videos apaisados o pequeños no llevan relleno
            boolean wanted = !sheet && w > root.getWidth() * 0.9f && shown > root.getHeight() * 0.65f;
            long now = video.isDirty() ? android.os.SystemClock.uptimeMillis()
                    : ((TextureView) video).getSurfaceTexture() == null ? 0
                    : ((TextureView) video).getSurfaceTexture().getTimestamp();
            long shape = ((w * 31L + h) * 31 + (long) (scale * 1000)) * 31 + (long) top * 31
                    + page.getHeight() + (wanted ? 1 : 0) * 1000003L;
            // Deslizar no obliga a recalcular: el relleno viaja dentro de la página
            if (shape == key && now == stamp) return;
            key = shape;
            stamp = now;
            if (wanted != ready || !wanted) {
                ready = wanted;
                if (!wanted) {
                    invalidateSelf();
                    return;
                }
            }
            float end = Math.min(h, (page.getHeight() - top) / scale);
            from = end - BAND_DP * dp;
            int height = (int) Math.ceil((page.getHeight() - top) / scale - from) + (int) (120 * dp);
            if (height <= 0 || w <= 0) return;
            stop = (page.getHeight() - top) / scale - from;
            unclip(host, page);
            node.setPosition(0, 0, w / SHRINK, height / SHRINK);
            RecordingCanvas c = node.beginRecording();
            c.drawColor(Color.BLACK);
            c.scale(1f / SHRINK, 1f / SHRINK);
            c.translate(0, -from);
            c.save();
            c.clipRect(0, from, w, end);
            v(c);
            c.restore();
            // Debajo se estira solo la zona baja, reflejada: los colores no saltan
            c.clipRect(0, end, w, from + height);
            c.translate(0, end);
            c.scale(1, -3);
            c.translate(0, -end);
            v(c);
            node.endRecording();
            setBounds(0, 0, root.getWidth(), root.getHeight());
            invalidateSelf();
        }

        private void v(Canvas c) { video.draw(c); }

        /** Dibuja el relleno en coordenadas de la ventana. */
        void drawAt(Canvas canvas, int originX, int originY) {
            if (!ready || !node.hasDisplayList()) return;
            int[] at = new int[2];
            video.getLocationInWindow(at);
            canvas.save();
            canvas.translate(at[0] - originX, at[1] - originY);
            canvas.scale(video.getScaleX(), video.getScaleY());
            canvas.translate(0, from);
            // Solo la página de abajo de la pantalla continúa bajo la barra; las demás terminan donde acaban
            boolean lower = at[1] + (from + stop) * video.getScaleY() > video.getRootView().getHeight() / 2f;
            if (!lower) canvas.clipRect(0, 0, video.getWidth(), stop);
            canvas.scale(SHRINK, SHRINK);
            canvas.drawRenderNode(node);
            canvas.restore();
        }

        @Override public void draw(Canvas canvas) {
            if (!ready || !node.hasDisplayList() || !canvas.isHardwareAccelerated()) return;
            canvas.save();
            canvas.translate(video.getLeft() + video.getTranslationX(), video.getTop() + video.getTranslationY());
            canvas.translate(video.getPivotX() * (1 - video.getScaleX()), video.getPivotY() * (1 - video.getScaleY()));
            canvas.scale(video.getScaleX(), video.getScaleY());
            canvas.translate(0, from);
            // Sin pasarse del final de la página, para no tapar la siguiente
            canvas.clipRect(0, 0, video.getWidth(), stop + 1);
            canvas.scale(SHRINK, SHRINK);
            canvas.drawRenderNode(node);
            canvas.restore();
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** El vidrio: graba lo que hay detrás y le aplica saturación, blur y refracción en la GPU. */
    private static final class Lens {
        private final RenderNode node = new RenderNode("gram_glass");
        private final RuntimeShader shader = new RuntimeShader(AGSL);
        private final boolean frosted;
        private int w, h;
        private boolean light;
        private final Rect seen = new Rect();
        /** Página ya grabada y su esquina en la ventana; sustituye a los videos. */
        RenderNode back;
        int bx, by;

        void light(boolean now) {
            if (now == light) return;
            light = now;
            w = 0; // obliga a rehacer el efecto
        }

        Lens(boolean frosted) { this.frosted = frosted; }

        private void size(int newW, int newH, float dp) {
            if (w == newW && h == newH) return;
            w = newW;
            h = newH;
            float r = Math.min(w, h) / 2f;
            node.setPosition(0, 0, w, h);
            Outline outline = new Outline();
            outline.setRoundRect(0, 0, w, h, r);
            node.setOutline(outline);
            node.setClipToOutline(true);
            shader.setFloatUniform("density", dp);
            shader.setFloatUniform("center", w / 2f, h / 2f);
            shader.setFloatUniform("size", w / 2f, h / 2f);
            shader.setFloatUniform("radius", r, r, r, r);
            shader.setFloatUniform("thickness", (frosted ? 11 : 9) * dp);
            shader.setFloatUniform("refract_index", 1.5f);
            shader.setFloatUniform("refract_intensity", frosted ? 0.75f : 0.48f);
            float a = light ? 0.62f : frosted ? 0.40f : 0.54f, gray = (light ? 246f : frosted ? 32f : 30f) / 255f * a;
            shader.setFloatUniform("foreground_color_premultiplied", gray, gray, gray, a);
            ColorMatrix saturation = new ColorMatrix();
            saturation.setSaturation(frosted ? 1.2f : 1.15f);
            float blur = (frosted ? 10 : 3.5f) * dp;
            node.setRenderEffect(RenderEffect.createChainEffect(
                    RenderEffect.createRuntimeShaderEffect(shader, "img"),
                    RenderEffect.createChainEffect(
                            RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP),
                            RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(saturation)))));
        }

        /** x, y: posición de la píldora en la ventana. */
        void draw(Canvas canvas, int x, int y, int width, int height, float dp) {
            if (width <= 0 || height <= 0 || !canvas.isHardwareAccelerated()) return;
            size(width, height, dp);
            RecordingCanvas c = node.beginRecording();
            c.drawColor(light ? 0xFFFFFFFF : 0xFF101010);
            int[] at = new int[2];
            if (back != null && back.hasDisplayList()) {
                c.save();
                c.translate(bx - x, by - y);
                c.drawRenderNode(back);
                c.restore();
            }
            if (back == null) for (Fill f : fills) f.drawAt(c, x, y);
            for (View v : media) {
                if (back != null || !v.isShown()) continue;
                v.getLocationInWindow(at);
                if (at[1] >= y + height || at[1] + v.getHeight() * v.getScaleY() <= y - height
                        || at[0] >= x + width || at[0] + v.getWidth() * v.getScaleX() <= x) continue;
                // En reposo, nada de lo que está bajo el paginador: ahí solo espera el video siguiente
                if (!swiping && (!v.getGlobalVisibleRect(seen) || Math.min(seen.bottom, mediaLimit) <= seen.top)) continue;
                c.save();
                if (!swiping) c.clipRect(seen.left - x, seen.top - y, seen.right - x,
                        Math.min(seen.bottom, mediaLimit) - y);
                c.translate(at[0] - x, at[1] - y);
                drawMedia(c, v);
                c.restore();
            }
            node.endRecording();
            canvas.drawRenderNode(node);
        }
    }

    /** Fondo de la barra original: los iconos, avisos y toques siguen siendo los de TikTok. */
    private static final class NavSkin extends Drawable {
        final ViewGroup bar;
        final Drawable original;
        private final Lens lens = new Lens(true);
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final ArrayList<View> cells = new ArrayList<>();

        NavSkin(ViewGroup bar) {
            this.bar = bar;
            original = bar.getBackground();
            bar.setBackground(this);
        }

        /** TikTok tiene su propio tema: los títulos oscuros indican el claro. */
        private boolean light() {
            ArrayList<View> text = new ArrayList<>();
            for (View cell : cells) labels(cell, text);
            if (text.isEmpty()) return false;
            int color = ((TextView) text.get(text.size() - 1)).getCurrentTextColor();
            return Color.luminance(color) < 0.4f;
        }

        /** 0 = completa con títulos, 1 = compacta solo con iconos. */
        float small;
        int state;
        /** Página sobre la barra, cuando no hay video. */
        View behind;
        boolean isLight;

        private float margin(float dp) { return (12 + 54 * small) * dp; }

        private float slot(float dp) {
            return (bar.getWidth() - 2 * margin(dp) - 8 * dp) / Math.max(1, cells.size());
        }

        private static void labels(View v, ArrayList<View> out) {
            if (v instanceof TextView) {
                String t = ((TextView) v).getText().toString();
                if (t.length() > 1 && !t.matches("[0-9+.]+")) out.add(v);
            }
            if (v instanceof ViewGroup)
                for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                    labels(((ViewGroup) v).getChildAt(i), out);
        }

        /** Reparte los botones originales dentro de la píldora; el toque se mueve con ellos. */
        void arrange() {
            float dp = bar.getResources().getDisplayMetrics().density, slot = slot(dp);
            float start = margin(dp) + 4 * dp;
            ArrayList<View> text = new ArrayList<>();
            for (int i = 0; i < cells.size(); i++) {
                View v = cells.get(i);
                if (v.getWidth() == 0) continue;
                v.setTranslationX(start + (i + 0.5f) * slot - (v.getLeft() + v.getWidth() / 2f));
                text.clear();
                labels(v, text);
                float dy = -dp;
                if (!text.isEmpty()) {
                    float labelTop = spot(text.get(0), v, null)[1];
                    dy = dy * (1 - small) + (bar.getHeight() / 2f - labelTop * 0.58f) * small;
                    for (View t : text) t.setTransitionAlpha(1 - small);
                }
                v.setTranslationY(dy);
                // La casilla se estrecha para no pisar a la vecina; el contenido no se deforma
                float k = Math.min(1f, slot / v.getWidth());
                v.setScaleX(k);
                if (v instanceof ViewGroup)
                    for (int j = 0; j < ((ViewGroup) v).getChildCount(); j++)
                        ((ViewGroup) v).getChildAt(j).setScaleX(1 / k);
            }
        }

        private final RenderNode page = new RenderNode("gram_page");

        /** Graba, tal cual y sin reflejar, el trozo de página que queda bajo la barra. */
        void recordBehind() {
            if (behind == null || behind.getWidth() == 0 || bar.getWidth() == 0) return;
            int[] at = new int[2], from = new int[2];
            bar.getLocationInWindow(at);
            behind.getLocationInWindow(from);
            page.setPosition(0, 0, bar.getWidth(), bar.getHeight());
            RecordingCanvas c = page.beginRecording();
            c.translate(from[0] - at[0], from[1] - at[1]);
            behind.draw(c);
            page.endRecording();
        }

        @Override public void draw(Canvas canvas) {
            float dp = bar.getResources().getDisplayMetrics().density;
            int[] at = new int[2], cell = new int[2];
            bar.getLocationInWindow(at);
            boolean feed = home || behind == null;
            boolean light = !feed && isLight;
            RectF pill = new RectF(margin(dp), 0, bar.getWidth() - margin(dp), bar.getHeight());
            lens.light(light);
            lens.back = feed ? null : page;
            lens.bx = at[0];
            lens.by = at[1];
            canvas.save();
            canvas.translate(pill.left, pill.top);
            lens.draw(canvas, at[0] + (int) pill.left, at[1] + (int) pill.top,
                    (int) pill.width(), (int) pill.height(), dp);
            canvas.restore();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(light ? 0x14000000 : 0x30FFFFFF);
            float half = slot(dp) / 2;
            for (View v : cells) {
                if (!selected(v)) continue;
                v.getLocationInWindow(cell);
                float center = cell[0] - at[0] + v.getWidth() * v.getScaleX() / 2;
                canvas.drawRoundRect(center - half, pill.top + 3 * dp, center + half, pill.bottom - 3 * dp,
                        pill.height(), pill.height(), paint);
            }
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private final float dp = getResources().getDisplayMetrics().density;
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

    private final class Glass extends View {
        private final Lens lens = new Lens(false);

        Glass(Context c) { super(c); }

        @Override protected void onDraw(Canvas canvas) {
            int[] at = new int[2];
            getLocationInWindow(at);
            lens.draw(canvas, at[0], at[1], getWidth(), getHeight(), dp);
        }
    }

    private final class Items extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private long down;

        Items(Context c) { super(c); }

        @Override protected void onDraw(Canvas canvas) {
            if (mode == LIVE) drawLive(canvas);
            else if (mode == SEARCH) drawSearch(canvas);
            else if (mode == BACK) drawBack(canvas);
            else if (!targets.isEmpty()) drawTitle(canvas, label(current(targets)));
        }

        private void line(float width) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(width * dp);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(Color.WHITE);
        }

        private void drawBack(Canvas canvas) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            line(2.1f);
            canvas.drawLine(cx - 8 * dp, cy, cx + 8 * dp, cy, paint);
            canvas.drawLine(cx - 8 * dp, cy, cx - 1 * dp, cy - 7 * dp, paint);
            canvas.drawLine(cx - 8 * dp, cy, cx - 1 * dp, cy + 7 * dp, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private void drawSearch(Canvas canvas) {
            float cx = getWidth() / 2f - 1.5f * dp, cy = getHeight() / 2f - 1.5f * dp;
            line(2.1f);
            canvas.drawCircle(cx, cy, 7 * dp, paint);
            canvas.drawLine(cx + 5 * dp, cy + 5 * dp, cx + 10 * dp, cy + 10 * dp, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        /** Tele con la palabra LIVE, dentro de la misma caja que la lupa. */
        private void drawLive(Canvas canvas) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            line(1.7f);
            canvas.drawRoundRect(cx - 10 * dp, cy - 5 * dp, cx + 10 * dp, cy + 9 * dp, 3.5f * dp, 3.5f * dp, paint);
            canvas.drawLine(cx - 4.5f * dp, cy - 9 * dp, cx, cy - 5 * dp, paint);
            canvas.drawLine(cx + 4.5f * dp, cy - 9 * dp, cx, cy - 5 * dp, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(6.8f * dp);
            paint.setFakeBoldText(true);
            canvas.drawText("LIVE", cx, cy + 4.4f * dp, paint);
            paint.setFakeBoldText(false);
        }

        /** «Para ti» con la doble flecha, centrado en la píldora. */
        private void drawTitle(Canvas canvas, String text) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setTextSize(17 * dp);
            paint.setFakeBoldText(true);
            float arrows = 10 * dp, gap = 10 * dp;
            float x = (getWidth() - paint.measureText(text) - gap - arrows) / 2, cy = getHeight() / 2f;
            canvas.drawText(text, x, cy - (paint.ascent() + paint.descent()) / 2, paint);
            x += paint.measureText(text) + gap;
            paint.setColor(0xB3FFFFFF);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.8f * dp);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            Path p = new Path();
            p.moveTo(x, cy - 2.5f * dp);
            p.lineTo(x + arrows / 2, cy - 7 * dp);
            p.lineTo(x + arrows, cy - 2.5f * dp);
            p.moveTo(x, cy + 2.5f * dp);
            p.lineTo(x + arrows / 2, cy + 7 * dp);
            p.lineTo(x + arrows, cy + 2.5f * dp);
            canvas.drawPath(p, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setFakeBoldText(false);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (targets.isEmpty() && mode != LIVE) return false;
            if (e.getAction() == MotionEvent.ACTION_DOWN) down = e.getEventTime();
            if (e.getAction() != MotionEvent.ACTION_UP) return true;
            if (mode == TOP && e.getEventTime() - down > 700) report(getRootView(), getContext());
            else if (mode == TOP) menu.open(targets, GramGlassPill.this);
            else if (mode == SEARCH || mode == BACK) click(targets.get(0));
            else if (liveIcon != null && label(liveIcon).equalsIgnoreCase("LIVE")) click(liveIcon);
            else openLive(getContext());
            return true;
        }
    }

    /** Card gris sólida con las opciones. Ocupa la pantalla para cerrarse al tocar fuera. */
    private static final class Menu extends View {
        private final float dp = getResources().getDisplayMetrics().density;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final ArrayList<View> options = new ArrayList<>();
        private final RectF card = new RectF();
        private View anchor;
        private int pressed = -1;

        Menu(Context c) {
            super(c);
            setVisibility(GONE);
            setElevation(24 * dp);
            setOutlineProvider(null);
            setFocusableInTouchMode(true);
        }

        void open(ArrayList<View> tabs, View under) {
            options.clear();
            options.addAll(tabs);
            options.sort((a, b) -> rank(a) - rank(b));
            anchor = under;
            pressed = -1;
            setVisibility(VISIBLE);
            bringToFront();
            requestFocus();
            setAlpha(0f);
            setScaleX(0.94f);
            setScaleY(0.94f);
            setPivotX(under.getX() + under.getWidth() / 2f);
            setPivotY(under.getY() + under.getHeight());
            animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start();
            invalidate();
        }

        void close() {
            if (getVisibility() != VISIBLE) return;
            animate().cancel();
            setVisibility(GONE);
            options.clear();
        }

        @Override public boolean onKeyPreIme(int code, KeyEvent e) {
            if (code != KeyEvent.KEYCODE_BACK) return super.onKeyPreIme(code, e);
            if (e.getAction() == KeyEvent.ACTION_UP) close();
            return true;
        }

        private static int rank(View v) {
            if (is(v, "para ti", "for you")) return 0;
            if (is(v, "siguiendo", "following")) return 1;
            return 2;
        }

        /** Separador entre los dos feeds principales y el resto. */
        private int split() {
            int n = 0;
            for (View v : options) if (rank(v) < 2) n++;
            return n < options.size() ? n : -1;
        }

        private float rowTop(int i) {
            int s = split();
            return card.top + 8 * dp + i * 46 * dp + (s >= 0 && i >= s ? 13 * dp : 0);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (options.isEmpty()) return;
            float w = 236 * dp, left = anchor.getX() + anchor.getWidth() / 2f - w / 2;
            float top = anchor.getY() + anchor.getHeight() + 8 * dp;
            float h = 16 * dp + options.size() * 46 * dp + (split() >= 0 ? 13 * dp : 0);
            card.set(left, top, left + w, top + h);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF2C2C2E);
            paint.setShadowLayer(18 * dp, 0, 6 * dp, 0x66000000);
            canvas.drawRoundRect(card, 24 * dp, 24 * dp, paint);
            paint.clearShadowLayer();
            View now = current(options);
            for (int i = 0; i < options.size(); i++) {
                View v = options.get(i);
                float y = rowTop(i), cy = y + 23 * dp;
                if (v == now || i == pressed) {
                    paint.setColor(i == pressed ? 0xFF48484A : 0xFF3A3A3C);
                    canvas.drawRoundRect(left + 8 * dp, y, left + w - 8 * dp, y + 46 * dp, 16 * dp, 16 * dp, paint);
                }
                icon(canvas, v, left + 34 * dp, cy);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.WHITE);
                paint.setTextAlign(Paint.Align.LEFT);
                paint.setTextSize(15 * dp);
                paint.setFakeBoldText(true);
                canvas.drawText(label(v), left + 58 * dp, cy - (paint.ascent() + paint.descent()) / 2, paint);
                paint.setFakeBoldText(false);
                if (v == now) {
                    Path check = new Path();
                    float x = left + w - 34 * dp;
                    check.moveTo(x, cy);
                    check.lineTo(x + 4 * dp, cy + 4 * dp);
                    check.lineTo(x + 12 * dp, cy - 5 * dp);
                    stroke();
                    canvas.drawPath(check, paint);
                }
            }
            if (split() >= 0) {
                float y = rowTop(split()) - 6.5f * dp;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x33FFFFFF);
                canvas.drawRect(left + 20 * dp, y, left + w - 20 * dp, y + dp, paint);
            }
        }

        private void stroke() {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.8f * dp);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(Color.WHITE);
        }

        /** Iconos de línea en una caja de 20 x 20 dp. */
        private void icon(Canvas canvas, View v, float cx, float cy) {
            Path p = new Path();
            if (is(v, "para ti", "for you")) { // persona
                p.addCircle(0, -4, 4, Path.Direction.CW);
                p.addRoundRect(-7, 3, 7, 9, 3, 3, Path.Direction.CW);
            } else if (is(v, "siguiendo", "following", "amigos", "friends")) { // dos personas
                p.addCircle(-3, -4, 3.5f, Path.Direction.CW);
                p.addRoundRect(-9, 3, 3, 9, 3, 3, Path.Direction.CW);
                p.addCircle(6, -3, 2.5f, Path.Direction.CW);
                p.moveTo(6, 3);
                p.quadTo(10, 3, 10, 8);
            } else if (is(v, "explor")) { // brújula
                p.addCircle(0, 0, 9, Path.Direction.CW);
                p.moveTo(4, -4); p.lineTo(1.5f, 1.5f); p.lineTo(-4, 4); p.lineTo(-1.5f, -1.5f); p.close();
            } else if (is(v, "tienda", "shop")) { // bolsa
                p.addRoundRect(-8, -4, 8, 9, 2, 2, Path.Direction.CW);
                p.moveTo(-4, -4); p.cubicTo(-4, -11, 4, -11, 4, -4);
            } else if (is(v, "live", "directo")) { // tele
                p.addRoundRect(-9, -5, 9, 8, 3, 3, Path.Direction.CW);
                p.moveTo(-4, -9); p.lineTo(0, -5); p.lineTo(4, -9);
            } else if (is(v, "stem", "cien")) { // matraz
                p.moveTo(-3, -9); p.lineTo(3, -9);
                p.moveTo(-2, -9); p.lineTo(-2, -3); p.lineTo(-7, 8); p.lineTo(7, 8); p.lineTo(2, -3); p.lineTo(2, -9);
            } else if (is(v, "drama")) { // video
                p.addRoundRect(-9, -8, 9, 8, 4, 4, Path.Direction.CW);
                p.moveTo(-3, -4); p.lineTo(4, 0); p.lineTo(-3, 4); p.close();
            } else if (is(v, "communit", "comunidad")) { // grupo
                p.addCircle(0, -4, 3.5f, Path.Direction.CW);
                p.addCircle(-7, 4, 2.5f, Path.Direction.CW);
                p.addCircle(7, 4, 2.5f, Path.Direction.CW);
                p.addRoundRect(-3, 3, 3, 9, 2, 2, Path.Direction.CW);
            } else { // lugar u otras
                p.moveTo(0, 9); p.cubicTo(-10, -1, -7, -9, 0, -9); p.cubicTo(7, -9, 10, -1, 0, 9);
                p.addCircle(0, -2, 2.5f, Path.Direction.CW);
            }
            stroke();
            canvas.save();
            canvas.translate(cx, cy);
            canvas.scale(dp, dp);
            paint.setStrokeWidth(1.7f);
            canvas.drawPath(p, paint);
            canvas.restore();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int hit = -1;
            if (card.contains(e.getX(), e.getY()))
                for (int i = 0; i < options.size(); i++)
                    if (e.getY() >= rowTop(i) && e.getY() < rowTop(i) + 46 * dp) hit = i;
            if (e.getAction() == MotionEvent.ACTION_UP) {
                View chosen = hit >= 0 ? options.get(hit) : null;
                if (chosen != null) {
                    close();
                    click(chosen);
                } else if (!card.contains(e.getX(), e.getY())) close();
                pressed = -1;
            } else pressed = e.getAction() == MotionEvent.ACTION_CANCEL ? -1 : hit;
            invalidate();
            return true;
        }
    }

    private static Menu menu;

    private static boolean english;

    /** Abre la sección LIVE con los enlaces internos de TikTok. */
    private static void openLive(Context c) {
        for (String link : new String[] {"snssdk1233://live/container", "aweme://live/container"}) {
            try {
                c.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse(link)).setPackage(c.getPackageName()));
                return;
            } catch (RuntimeException e) {
                // Se prueba el siguiente
            }
        }
        Toast.makeText(c, "No se pudo abrir LIVE", Toast.LENGTH_SHORT).show();
    }

    // ---------- autor abajo a la izquierda y píldora lateral ----------

    private static String social = "sin intentar";
    private static Touch touch;
    private static final ArrayList<Card> cards = new ArrayList<>();

    private static boolean ours(View v) {
        return v instanceof GramGlassPill || v instanceof Menu || v instanceof Touch || v instanceof Under;
    }

    private static void walk(View v, ArrayList<View> out) {
        if (v.getVisibility() != View.VISIBLE || ours(v)) return;
        out.add(v);
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                walk(((ViewGroup) v).getChildAt(i), out);
    }

    /** TikTok puede ocultar su interfaz bajando la opacidad de un contenedor. */
    private static boolean faded(View v) {
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent())
            if (((View) p).getAlpha() < 0.05f) return true;
        return false;
    }

    /** «Peter Mowry profile» o «Perfil de Peter Mowry»; vacío si no es la foto de un autor. */
    private static String owner(View v) {
        if (v.getContentDescription() == null) return "";
        String info = v.getContentDescription().toString().toLowerCase(java.util.Locale.ROOT).trim();
        if (!info.contains("profile") && !info.contains("perfil")) return "";
        String who = info.replaceAll("(['’]s)? profile$", "").replaceAll("^(foto de )?perfil de ", "").trim();
        return who.equals(info) ? "" : who;
    }

    private static boolean matches(View v, String who) {
        if (!(v instanceof TextView)) return false;
        String t = label(v).split("[·\n]", -1)[0].replaceAll("(…|\\.\\.\\.)\\s*$", "").trim().toLowerCase(java.util.Locale.ROOT);
        return t.length() > 0 && (t.equals(who) || (t.length() > 2 && who.startsWith(t)));
    }

    /** Sube hasta la casilla de la columna que contiene la foto. */
    private static View slot(View v, View root) {
        while (v.getParent() instanceof View) {
            View p = (View) v.getParent();
            if (p.getWidth() >= root.getWidth() * 0.3f || p.getHeight() >= root.getHeight() * 0.1f) break;
            v = p;
        }
        return v;
    }

    /** Posición de maquetación dentro de la página, sin contar lo que movemos nosotros. */
    private static float[] spot(View v, View page, View moved) {
        float x = 0, y = 0;
        while (v != page && v.getParent() instanceof View) {
            View p = (View) v.getParent();
            x += v.getLeft() - p.getScrollX() + (v == moved ? 0 : v.getTranslationX());
            y += v.getTop() - p.getScrollY() + (v == moved ? 0 : v.getTranslationY());
            v = p;
        }
        return new float[] {x, y};
    }

    private static void unclip(View v, View page) {
        int limit = (int) (v.getRootView().getHeight() * 0.85f);
        for (ViewParent p = v.getParent(); p instanceof ViewGroup; p = p.getParent()) {
            ViewGroup g = (ViewGroup) p;
            if (g.getClipChildren()) g.setClipChildren(false);
            // Nunca se sigue por encima de una página: el paginador debe seguir recortando
            if (g == page || g.getHeight() >= limit) break;
        }
    }

    /** El bloque de autor de una página, hecho con las vistas originales y su propia maquetación. */
    private static final class Card extends Drawable {
        final View page, item, face;
        final TextView name;
        final String who;
        View plus, badge;
        boolean follow;
        private int drawn = -1;
        private final float dp;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int left, top, right, bottom, minHeight, maxWidth, gravity, height, width;
        private final android.text.TextUtils.TruncateAt ellipsize;

        Card(View page, View item, View face, TextView name, String who) {
            this.page = page;
            this.item = item;
            this.face = face;
            this.name = name;
            this.who = who;
            dp = name.getResources().getDisplayMetrics().density;
            left = name.getPaddingLeft();
            top = name.getPaddingTop();
            right = name.getPaddingRight();
            bottom = name.getPaddingBottom();
            minHeight = name.getMinHeight();
            maxWidth = name.getMaxWidth();
            gravity = name.getGravity();
            height = name.getLayoutParams().height;
            width = name.getLayoutParams().width;
            ellipsize = name.getEllipsize();
            setBounds(0, 0, 4000, 400);
            name.getOverlay().add(this);
        }

        private CharSequence seenText, seenDescription;
        private boolean same;

        boolean valid() {
            if (!item.isAttachedToWindow() || !name.isAttachedToWindow() || !face.isAttachedToWindow()) return false;
            if (seenText != name.getText() || seenDescription != face.getContentDescription()) {
                seenText = name.getText();
                seenDescription = face.getContentDescription();
                same = owner(face).equals(who) && matches(name, who);
            }
            return same;
        }

        void findPlus() {
            ArrayList<View> inside = new ArrayList<>();
            walk(item, inside);
            for (View v : inside)
                if (v.getClass().getSimpleName().equals("TuxIconView")) {
                    plus = v;
                    View p = (View) v.getParent();
                    badge = p.getHeight() < item.getHeight() * 0.7f ? p : v;
                }
        }

        private boolean canFollow() {
            if (plus == null || plus.getWidth() == 0) return false;
            for (View v = plus; v != item; v = (View) v.getParent())
                if (v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.05f || !(v.getParent() instanceof View))
                    return false;
            return true;
        }

        /** Reserva sitio dentro del propio nombre: TikTok recoloca solo todo lo de arriba y abajo. */
        void layout(View root) {
            follow = canFollow();
            int before = left + face.getWidth() + (int) (10 * dp);
            int after = right + (follow ? (int) (80 * dp) : 0);
            // Termina antes de la columna derecha; lo que no quepa se desvanece
            int max = (int) (root.getWidth() * 0.82f - spot(name, page, name)[0]);
            ViewGroup.LayoutParams p = name.getLayoutParams();
            int h = height > 0 ? Math.max(height, face.getHeight()) : height;
            int w = width == ViewGroup.LayoutParams.MATCH_PARENT ? ViewGroup.LayoutParams.WRAP_CONTENT : width;
            if (p.height != h || p.width != w) {
                p.height = h;
                p.width = w;
                name.setLayoutParams(p);
            }
            if (name.getPaddingLeft() != before || name.getPaddingRight() != after)
                name.setPadding(before, top, after, bottom);
            if (name.getMaxWidth() != max) name.setMaxWidth(max);
            if (name.getMinHeight() != face.getHeight()) name.setMinHeight(face.getHeight());
            int g = (gravity & ~Gravity.VERTICAL_GRAVITY_MASK) | Gravity.CENTER_VERTICAL;
            if (name.getGravity() != g) name.setGravity(g);
            if (name.getEllipsize() != null) name.setEllipsize(null);
            if (!name.isHorizontalFadingEdgeEnabled()) {
                name.setHorizontallyScrolling(true);
                name.setHorizontalFadingEdgeEnabled(true);
                name.setFadingEdgeLength((int) (24 * dp));
            }
        }

        void apply(View root) {
            unclip(item, page);
            unclip(name, page);
            float[] n = spot(name, page, name), f = spot(face, page, item);
            item.setTranslationX(n[0] + left - f[0]);
            item.setTranslationY(n[1] + name.getHeight() / 2f - (f[1] + face.getHeight() / 2f));
            if (badge != null) badge.setTransitionAlpha(0f);
            if (follow != canFollow()) layout(root);
            int state = name.getWidth() * 2 + (follow ? 1 : 0);
            if (state != drawn) {
                drawn = state;
                invalidateSelf();
            }
        }

        void restore() {
            item.setTranslationX(0);
            item.setTranslationY(0);
            if (badge != null) badge.setTransitionAlpha(1f);
            name.getOverlay().remove(this);
            ViewGroup.LayoutParams p = name.getLayoutParams();
            p.height = height;
            p.width = width;
            name.setLayoutParams(p);
            name.setPadding(left, top, right, bottom);
            name.setMaxWidth(maxWidth);
            name.setMinHeight(minHeight);
            name.setGravity(gravity);
            name.setEllipsize(ellipsize);
            name.setHorizontallyScrolling(false);
            name.setHorizontalFadingEdgeEnabled(false);
        }

        float buttonLeft() { return name.getWidth() - name.getPaddingRight() + right + 8 * dp; }

        float buttonWidth() { return 72 * dp; }

        @Override public void draw(Canvas canvas) {
            if (!follow) return;
            float x = buttonLeft(), cy = name.getHeight() / 2f, h = 28 * dp;
            paint.setColor(0xFFFE2C55);
            canvas.drawRoundRect(x, cy - h / 2, x + buttonWidth(), cy + h / 2, h / 2, h / 2, paint);
            paint.setColor(Color.WHITE);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(13 * dp);
            paint.setFakeBoldText(true);
            canvas.drawText(english ? "Follow" : "Seguir", x + buttonWidth() / 2,
                    cy - (paint.ascent() + paint.descent()) / 2, paint);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Busca los autores de todas las páginas, también las precargadas. */
    private static void scan(View root, ArrayList<View> all) {
        for (java.util.Iterator<Card> it = cards.iterator(); it.hasNext(); ) {
            Card c = it.next();
            if (c.valid()) {
                c.findPlus();
                c.layout(root);
                continue;
            }
            c.restore();
            it.remove();
        }
        int faces = 0;
        for (View face : all) {
            String who = owner(face);
            if (who.isEmpty() || face.getWidth() == 0 || face.getWidth() > root.getWidth() * 0.3f) continue;
            faces++;
            boolean known = false;
            for (Card c : cards) known |= c.face == face;
            if (known) continue;
            int[] at = new int[2];
            face.getLocationInWindow(at);
            if (at[0] + face.getWidth() / 2 < root.getWidth() * 0.75f) continue;
            View page = face;
            while (page.getParent() instanceof View
                    && (page.getHeight() < root.getHeight() * 0.6f || page.getWidth() < root.getWidth() * 0.9f))
                page = (View) page.getParent();
            // Primero el nombre por su identificador; si no es el del autor, se busca en toda la página
            ArrayList<View> inside = new ArrayList<>();
            View direct = page.findViewById(NAME_ID);
            if (direct != null && direct.isShown() && matches(direct, who)) inside.add(direct);
            else walk(page, inside);
            for (View name : inside) {
                if (!matches(name, who) || name.getWidth() == 0) continue;
                float[] p = spot(name, page, name);
                if (p[0] > root.getWidth() / 2f || p[1] < page.getHeight() * 0.5f) continue;
                english = face.getContentDescription().toString().toLowerCase(java.util.Locale.ROOT)
                        .contains("profile");
                Card card = new Card(page, slot(face, root), face, (TextView) name, who);
                card.findPlus();
                card.layout(root);
                card.apply(root);
                cards.add(card);
                break;
            }
        }
        social = "fotos " + faces + ", colocadas " + cards.size();
    }

    /** Zona táctil invisible: la foto y el botón quedan fuera de los límites de sus contenedores. */
    private static final class Touch extends View {
        Card card;
        private boolean onButton;

        Touch(Context c) {
            super(c);
            setElevation(8 * getResources().getDisplayMetrics().density);
            setOutlineProvider(null);
        }

        /** Elige la página que está en pantalla y se coloca sobre su bloque. */
        void track(boolean home) {
            card = null;
            View root = getRootView();
            int[] at = new int[2];
            if (home && !sheet)
                for (Card c : cards) {
                    if (!c.name.isShown() || faded(c.name)) continue;
                    c.name.getLocationInWindow(at);
                    if (at[1] > root.getHeight() * 0.4f && at[1] < Math.min(feedBottom, root.getHeight())) {
                        card = c;
                        setTranslationY(at[1] + c.name.getHeight() / 2f - getHeight() / 2f);
                        break;
                    }
                }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (card == null) return false;
            float dp = getResources().getDisplayMetrics().density;
            int[] name = new int[2], face = new int[2];
            card.name.getLocationInWindow(name);
            card.face.getLocationInWindow(face);
            float x = e.getX(), button = name[0] + card.buttonLeft();
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                onButton = card.follow && x >= button && x <= button + card.buttonWidth();
                boolean onFace = x >= face[0] && x <= face[0] + card.face.getWidth() + 4 * dp;
                return onButton || onFace;
            }
            if (e.getAction() == MotionEvent.ACTION_UP) click(onButton ? card.plus : card.face);
            return true;
        }
    }

    /** Diagnóstico: textos y descripciones de la mitad inferior. */
    private static void texts(View root, View window, StringBuilder out) {
        ArrayList<View> all = new ArrayList<>();
        walk(root, all);
        int[] at = new int[2];
        for (View v : all) {
            v.getLocationInWindow(at);
            if (label(v).isEmpty() && v.getContentDescription() == null) continue;
            if (area(v) == 0 || out.length() > 12000) continue;
            out.append(v.getClass().getName()).append(" #").append(Integer.toHexString(v.getId())).append(' ').append(at[0]).append(',').append(at[1])
               .append(' ').append(v.getWidth()).append('x').append(v.getHeight()).append(" t='")
               .append(label(v)).append("' d='").append(v.getContentDescription()).append('\'');
            // Los contenedores dicen dónde está la tira, el bloque del autor y el panel
            View p = v;
            for (int i = 0; i < 3 && p.getParent() instanceof View; i++) {
                p = (View) p.getParent();
                out.append(" < ").append(p.getClass().getSimpleName()).append(" #").append(Integer.toHexString(p.getId()));
            }
            out.append('\n');
        }
    }

    /** Pestaña activa; si ninguna lo dice, la primera. */
    private static View current(ArrayList<View> tabs) {
        for (View v : tabs) if (selected(v)) return v;
        return tabs.get(0);
    }

    private static boolean is(View v, String... names) {
        String s = label(v).toLowerCase(java.util.Locale.ROOT);
        for (String n : names) if (s.contains(n)) return true;
        return false;
    }

    /** Todas las pestañas, también las que quedan fuera de la pantalla al deslizar la tira. */
    private static void collectTabs(View v, ArrayList<View> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        int before = out.size();
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                collectTabs(((ViewGroup) v).getChildAt(i), out);
        if (before != out.size() || v.getWidth() == 0 || label(v).isEmpty() || label(v).matches("[0-9+]+")) return;
        for (View o : out) if (label(o).equalsIgnoreCase(label(v))) return;
        out.add(v);
    }

    private void show(ArrayList<View> now) {
        for (View old : targets) if (mode != TOP && !now.contains(old)) old.setAlpha(1f);
        targets.clear();
        targets.addAll(now);
        if (mode != TOP) for (View v : now) v.setAlpha(0f);
        setVisibility(now.isEmpty() ? View.GONE : View.VISIBLE);
        items.invalidate();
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

    private static boolean onScreen(View root, int id) {
        View v = root.findViewById(id);
        return v != null && v.isShown() && area(v) > 0 && topOf(v) > 0 && topOf(v) < root.getHeight();
    }

    private static int topOf(View v) {
        int[] at = new int[2];
        v.getLocationInWindow(at);
        return at[1];
    }

    private static ViewGroup pager;
    private static boolean swiping;
    private static int mediaLimit = Integer.MAX_VALUE;
    private static void trackPager() {
        if (pager == null || !pager.isShown()) {
            pager = null;
            for (View m : media) {
                for (ViewParent p = m.getParent(); p instanceof ViewGroup && pager == null; p = p.getParent())
                    if (p.getClass().getName().contains("VerticalViewPager") && ((View) p).isShown())
                        pager = (ViewGroup) p;
                if (pager != null) break;
            }
        }
        boolean now = false;
        mediaLimit = Integer.MAX_VALUE;
        if (pager != null) {
            int[] at = new int[2], child = new int[2];
            pager.getLocationInWindow(at);
            mediaLimit = at[1] + pager.getHeight();
            for (int i = 0; i < pager.getChildCount(); i++) {
                pager.getChildAt(i).getLocationInWindow(child);
                int off = Math.abs(child[1] - at[1]);
                if (off > 2 && off < pager.getHeight() - 2) now = true;
            }
        }
        swiping = now;
    }

    private static Under under;

    /** Lo que sigue bajo el video: su relleno en reposo y los videos en movimiento al deslizar. */
    private static void continuation(Canvas canvas, int originX, int originY) {
        if (!swiping) {
            for (Fill f : fills) if (f.video.isShown()) f.drawAt(canvas, originX, originY);
            return;
        }
        int[] from = new int[2];
        canvas.save();
        canvas.clipRect(-10000, mediaLimit - originY, 10000, 10000);
        for (View m : media) {
            if (!m.isShown()) continue;
            m.getLocationInWindow(from);
            canvas.save();
            canvas.translate(from[0] - originX, from[1] - originY);
            drawMedia(canvas, m);
            canvas.restore();
        }
        canvas.restore();
    }

    /** Vista propia detrás de la barra: continúa el video mientras se desliza, sin depender del recorte de TikTok. */
    private static final class Under extends View {
        Under(Context c) { super(c); }

        @Override protected void onDraw(Canvas canvas) {
            if (sheet || skin == null || skin.behind != null) return;
            int[] at = new int[2];
            getLocationInWindow(at);
            continuation(canvas, at[0], at[1]);
        }
    }

    private static int area(View v) {
        Rect r = new Rect();
        return v.getGlobalVisibleRect(r) ? r.width() * r.height() : 0;
    }

    /** Diagnóstico: mantener presionada la píldora de arriba. */
    private static void report(View root, Context c) {
        StringBuilder out = new StringBuilder(VERSION + " " + social + ", medios " + media.size() + ", barra " + (skin != null)
                + ", progreso " + (seek != null) + "\nError: " + c.getSharedPreferences("gram", 0).getString("error", "ninguno") + "\n");
        for (Card card : cards) {
            if (skin != null || !card.name.isShown() || area(card.name) == 0) continue;
            View v = card.name;
            for (int level = 0; level < 3 && v.getParent() instanceof ViewGroup; level++) v = (View) v.getParent();
            tree(v, 0, out);
        }
        if (skin != null) {
            View v = skin.bar;
            for (int level = 0; level < 4 && v.getParent() instanceof ViewGroup; level++) {
                ViewGroup p = (ViewGroup) v.getParent();
                out.append("Barra ").append(level).append(": ").append(p.getClass().getName()).append(' ')
                   .append(p.getHeight()).append(" pad ").append(p.getPaddingBottom()).append('\n');
                for (int i = 0; i < p.getChildCount(); i++) {
                    View x = p.getChildAt(i);
                    ViewGroup.LayoutParams lp = x.getLayoutParams();
                    out.append(i == p.indexOfChild(v) ? "* " : "  ").append(x.getClass().getSimpleName())
                       .append(" y=").append(x.getTop()).append(" h=").append(x.getHeight()).append('/')
                       .append(lp == null ? 0 : lp.height).append(" mb=")
                       .append(lp instanceof ViewGroup.MarginLayoutParams ? ((ViewGroup.MarginLayoutParams) lp).bottomMargin : 0)
                       .append(x.getVisibility() == View.VISIBLE ? "" : " oculto").append('\n');
                }
                v = p;
            }
        }
        out.append("Fuera del feed: ").append(lower);
        out.append("Panel: ").append(panel);
        texts(root, root, out);
        ((android.content.ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE))
                .setPrimaryClip(android.content.ClipData.newPlainText("glass", out));
        new android.app.AlertDialog.Builder(c).setMessage(out).show();
    }

    private static void tree(View v, int depth, StringBuilder out) {
        if (v.getVisibility() != View.VISIBLE || out.length() > 5000) return;
        for (int i = 0; i < depth; i++) out.append('·');
        out.append(v.getClass().getSimpleName()).append(' ').append(v.getLeft()).append(',').append(v.getTop())
           .append(' ').append(v.getWidth()).append('x').append(v.getHeight()).append(' ').append(label(v)).append('\n');
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) tree(((ViewGroup) v).getChildAt(i), depth + 1, out);
    }

    private static boolean isInPill(View v) {
        for (ViewParent p = v.getParent(); p != null; p = p.getParent())
            if (p instanceof GramGlassPill) return true;
        return false;
    }

    private static final java.util.HashMap<String, java.lang.ref.WeakReference<View>> remembered =
            new java.util.HashMap<>();

    private static boolean usable(View v, View root, boolean top) {
        int[] at = new int[2];
        v.getLocationInWindow(at);
        boolean zone = top ? at[1] < root.getHeight() / 5 : at[1] > root.getHeight() * 4 / 5;
        return zone && v.isShown() && area(v) > 0 && !isInPill(v) && owner(v).isEmpty();
    }

    private static View find(View root, boolean top, String... names) {
        String key = top + names[0];
        java.lang.ref.WeakReference<View> old = remembered.get(key);
        View last = old == null ? null : old.get();
        if (last != null && last.isAttachedToWindow() && last.getRootView() == root && usable(last, root, top)) {
            String text = (last.getContentDescription() + " "
                    + (last instanceof TextView ? ((TextView) last).getText() : "")).toLowerCase(java.util.Locale.ROOT);
            for (String n : names) if (text.contains(n.toLowerCase(java.util.Locale.ROOT))) return last;
        }
        ArrayList<View> found = new ArrayList<>();
        for (String n : names)
            root.findViewsWithText(found, n, View.FIND_VIEWS_WITH_TEXT | View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        for (View v : found) {
            if (!usable(v, root, top)) continue;
            remembered.put(key, new java.lang.ref.WeakReference<>(v));
            return v;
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

    private static void findMedia(View v, View root, ArrayList<View> out) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() == 0f || ours(v)) return;
        if (v instanceof TextureView) {
            if (((TextureView) v).isAvailable()) out.add(v);
        } else if (v instanceof ImageView && ((ImageView) v).getDrawable() != null
                && v.getWidth() > root.getWidth() * 0.7f && v.getHeight() > root.getHeight() * 0.3f) out.add(v);
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                findMedia(((ViewGroup) v).getChildAt(i), root, out);
    }

    private static void refreshMedia(View root) {
        media.clear();
        findMedia(root, root, media);
        for (java.util.Iterator<Fill> it = fills.iterator(); it.hasNext(); ) {
            Fill f = it.next();
            if (media.contains(f.video) && f.video.getParent() == f.host) continue;
            f.host.getOverlay().remove(f);
            it.remove();
        }
        if (shopping) {
            for (Fill f : fills) f.host.getOverlay().remove(f);
            fills.clear();
        }
        for (View v : media) {
            boolean known = !(v.getParent() instanceof ViewGroup);
            for (Fill f : fills) known |= f.video == v;
            if (!known && !shopping && v instanceof TextureView) fills.add(new Fill(v));
        }
    }

    private static void update(ViewGroup root, GramGlassPill top, GramGlassPill search, GramGlassPill live,
            ArrayList<View> all) {
        float d = root.getResources().getDisplayMetrics().density;
        refreshMedia(root);
        // Repinta de vez en cuando aunque el video no avise: evita que se quede gris
        if (++passes % 4 == 0 || !media.equals(drawnMedia)) {
            drawnMedia.clear();
            drawnMedia.addAll(media);
            top.glass.invalidate();
            search.glass.invalidate();
            live.glass.invalidate();
        }
        ArrayList<View> none = new ArrayList<>();
        // Con el paginador a la vista es el feed, aunque el video sea apaisado
        boolean video = bigVideo(root) || (pager != null && pager.isShown());
        searching = searchOpen(root, root.getHeight());
        // La barra «Agregar comentario» de un video abierto no es el panel de comentarios
        panelOpen = onScreen(root, TITLE_ID) || commentsOpen(root, root.getHeight());
        if (panelOpen && passes % 4 == 1) panelViews(root);
        sheet = panelOpen || (!video && bottomInput(root, root.getHeight()));
        searchField = null;
        skinFields(root, all);
        // Red de seguridad: aunque no se haya detectado el cambio, el vidrio se redibuja cada ciclo
        if (passes % 4 == 0) for (FieldSkin f : skins.values()) f.invalidateSelf();
        GramGlassPill back = null;
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (child instanceof GramGlassPill && ((GramGlassPill) child).mode == BACK) back = (GramGlassPill) child;
        }
        if (back != null) {
            ArrayList<View> arrow = new ArrayList<>();
            View found = searching && !video ? null : backArrow(all, d);
            if (found != null) {
                int size = (int) (40 * d);
                int[] at = new int[2], base = new int[2];
                found.getLocationInWindow(at);
                root.getLocationInWindow(base);
                setBounds(back, Math.max(0, at[0] - base[0] + (found.getWidth() - size) / 2),
                        at[1] - base[1] + (found.getHeight() - size) / 2, size, size);
                arrow.add(found);
                back.glass.invalidate();
            }
            back.show(arrow);
        }

        // Barra de abajo: solo se le cambia el fondo
        // Identificadores del diseño principal de TikTok 48.3.3; si fallan, se busca por los textos
        View own = root.findViewById(NAV_ID);
        ViewGroup bar = own instanceof ViewGroup && own.isShown() && own.getHeight() > 0 ? (ViewGroup) own
                : common(find(root, false, "Inicio", "Home"), find(root, false, "Perfil", "Profile"));
        // La línea que TikTok pone sobre su barra cruzaría los lados vacíos
        View divider = root.findViewById(DIVIDER_ID);
        if (divider != null) divider.setTransitionAlpha(0f);
        ArrayList<View> cells = new ArrayList<>();
        while (bar != null) {
            cells.clear();
            ViewGroup only = null;
            for (int i = 0; i < bar.getChildCount(); i++) {
                View child = bar.getChildAt(i);
                if (child.isShown() && child.getWidth() > 0 && child.getHeight() > 0) {
                    cells.add(child);
                    if (child instanceof ViewGroup && child.getWidth() > root.getWidth() * 0.8f) only = (ViewGroup) child;
                }
            }
            if (cells.size() >= 4 || only == null) break;
            bar = only;
        }
        feedBottom = Integer.MAX_VALUE;
        if (bar != null && cells.size() >= 4 && cells.size() <= 6 && bar.getHeight() < root.getHeight() / 8) {
            if (skin == null || skin.bar != bar || bar.getBackground() != skin) {
                if (skin != null && skin.bar.getBackground() == skin) skin.bar.setBackground(skin.original);
                skin = new NavSkin(bar);
                if (shrink != null) shrink.cancel();
                shrinkTo = 0;
            }
            skin.cells.clear();
            skin.cells.addAll(cells);
            // Un poco más arriba, para no pegarse a la navegación del sistema
            // Con los comentarios abiertos se saca de la pantalla, para que no tape ni reciba toques
            bar.setTranslationY(sheet ? bar.getHeight() * 3 : -LIFT_DP * d);
            if (bar.getParent() instanceof FrameLayout && (under == null || under.getParent() != bar.getParent())) {
                if (under != null && under.getParent() instanceof ViewGroup) ((ViewGroup) under.getParent()).removeView(under);
                under = null;
                FrameLayout parent = (FrameLayout) bar.getParent();
                for (int i = 0; i < parent.getChildCount(); i++)
                    if (parent.getChildAt(i) instanceof Under) under = (Under) parent.getChildAt(i);
                if (under == null) {
                    under = new Under(root.getContext());
                    parent.addView(under, parent.indexOfChild(bar),
                            new FrameLayout.LayoutParams(-1, bar.getHeight(), Gravity.BOTTOM));
                }
            }
            int[] edge = new int[2];
            bar.getLocationInWindow(edge);
            if (under != null) under.invalidate();
            // Su sitio real, aunque ahora esté desplazada
            feedBottom = edge[1] - (int) bar.getTranslationY() - (int) (LIFT_DP * d);
            // En Inbox y Perfil manda la pestaña: el feed puede seguir "visible" por detrás
            boolean listTab = false;
            for (View cell : cells)
                listTab |= selected(cell) && is(cell, "inbox", "mensajes", "bandeja", "profile", "perfil");
            boolean onFeed = video && !listTab;
            for (View v = (View) bar.getParent(); v != null && v.getHeight() < root.getHeight() / 5;
                    v = v.getParent() instanceof View ? (View) v.getParent() : null)
                if (v.getBackground() != null) v.getBackground().mutate().setAlpha(onFeed ? 0 : 255);
            View behind = onFeed ? null : pageBehind(bar, root);
            boolean changed = behind != skin.behind;
            skin.behind = behind;
            if (!video && passes % 4 == 1) skin.isLight = skin.light();
            if (changed && !video) skin.isLight = skin.light();
            skin.arrange();
            int state = video ? 1 : 2;
            for (View cell : cells) state = state * 31 + (selected(cell) ? 1 : 0);
            if (!video && (changed || passes % 4 == 0)) skin.recordBehind();
            if (changed || state != skin.state || passes % 4 == 0) {
                skin.state = state;
                skin.invalidateSelf();
            }
            findSeek(root, all);
            if (onFeed) hideShade(root, all);
            else for (View cell : cells)
                if (selected(cell) && is(cell, "inbox", "mensajes", "bandeja", "profile", "perfil",
                        "friends", "amigos")) {
                    reachBottom(root, all, bar.getHeight());
                    if (passes % 8 == 3) lowerViews(root, all, edge[1], label(cell));
                }
        }

        if (searching && !video) {
            top.show(none);
            search.show(none);
            live.show(none);
            live.setVisibility(View.GONE);
            menu.close();
            home = false;
            return;
        }
        ArrayList<View> tabs = new ArrayList<>();
        ViewGroup strip = common(find(root, true, "Para ti", "For You"), find(root, true, "Siguiendo", "Following"));
        if (strip != null) collectTabs(strip, tabs);
        sortBy(tabs, 0);
        if (tabs.size() < 2 || tabs.size() > 10) tabs.clear();
        else strip.setAlpha(0f);
        // Shop tiene su propia cabecera: ahí no se cambia nada arriba ni se añade relleno
        shopping = !tabs.isEmpty() && label(current(tabs)).matches("(?i)shop|tienda");
        if (shopping) {
            strip.setAlpha(1f);
            tabs.clear();
        }

        View lupa = root.findViewById(SEARCH_ID);
        // El mismo identificador puede estar en una pantalla oculta: se comprueba antes de usarlo
        if (lupa == null || !lupa.isShown() || area(lupa) == 0 || topOf(lupa) >= root.getHeight() / 5)
            lupa = find(root, true, "Buscar", "Search");
        ArrayList<View> found = new ArrayList<>(), lives = new ArrayList<>();
        int size = (int) (44 * d), side = (int) (14 * d), y = (int) (30 * d);
        if (lupa != null && !tabs.isEmpty() && !(lupa instanceof TextView && ((TextView) lupa).length() > 0) && lupa.getWidth() < 90 * d) {
            found.add(lupa);
            int[] at = new int[2], base = new int[2];
            lupa.getLocationInWindow(at);
            root.getLocationInWindow(base);
            y = at[1] - base[1] + (lupa.getHeight() - size) / 2;
        }
        liveIcon = null;
        if (!tabs.isEmpty()) {
            hideLeftEdge(root, root.getWidth(), y - (int) (6 * d), y + size + (int) (6 * d), lives);
            for (java.util.Iterator<View> it = tabs.iterator(); it.hasNext(); ) {
                View tab = it.next();
                if (!label(tab).equalsIgnoreCase("LIVE")) continue;
                liveIcon = tab;
                it.remove();
            }
        }
        setBounds(live, side, y, size, size);
        setBounds(search, root.getWidth() - side - size, y, size, size);
        live.show(lives);
        live.setVisibility(tabs.isEmpty() ? View.GONE : View.VISIBLE);
        search.show(found);
        if (!tabs.isEmpty()) {
            Paint text = new Paint();
            text.setTextSize(17 * d);
            text.setFakeBoldText(true);
            int w = Math.max((int) (140 * d), (int) (text.measureText(label(current(tabs))) + 62 * d));
            setBounds(top, (root.getWidth() - w) / 2, y, w, size);
        } else menu.close();
        home = !tabs.isEmpty();
        if (home) shrink(0);
        top.show(tabs);
    }

    private static void findSeek(View root, ArrayList<View> all) {
        seek = null;
        int[] at = new int[2];
        for (View v : all) {
            if (!(v instanceof SeekBar) || v.getWidth() < root.getWidth() * 0.7f || area(v) == 0) continue;
            v.getLocationInWindow(at);
            if (Math.abs(at[1] + v.getHeight() / 2 - feedBottom) < root.getHeight() / 25) seek = (SeekBar) v;
        }
        // La línea recta original se oculta; al arrastrarla vuelve a verse
        if (seek != null) {
            float d = root.getResources().getDisplayMetrics().density;
            seek.setTransitionAlpha(1f);
            seek.setTranslationY(-(4 + LIFT_DP) * d);
            seek.setScaleX(Math.min(1f, (root.getWidth() - 56 * d) / seek.getWidth()));
        }
    }

    /** Diagnóstico del panel: tamaños de la lista, de la barra de escritura y de quienes las contienen. */
    private static void panelViews(View root) {
        StringBuilder out = new StringBuilder("\n");
        int[] at = new int[2];
        for (int id : new int[] {0x7f0a18eb, 0x7f0a1886}) {
            out.append(id == 0x7f0a18eb ? "lista\n" : "escritura\n");
            for (View v = root.findViewById(id); v != null && out.length() < 3000;
                    v = v.getParent() instanceof View ? (View) v.getParent() : null) {
                v.getLocationInWindow(at);
                ViewGroup.LayoutParams p = v.getLayoutParams();
                out.append(v.getClass().getName()).append(" #").append(Integer.toHexString(v.getId()))
                   .append(" y=").append(at[1]).append(" h=").append(v.getHeight()).append('/')
                   .append(p == null ? 0 : p.height).append(" pad=").append(v.getPaddingBottom()).append(" mb=")
                   .append(p instanceof ViewGroup.MarginLayoutParams ? ((ViewGroup.MarginLayoutParams) p).bottomMargin : 0)
                   .append(v.getBackground() != null ? " fondo" : "").append('\n');
            }
        }
        panel = out.toString();
    }

    /** Diagnóstico de Inbox y Perfil: qué vistas anchas llegan a la zona de la barra. */
    private static void lowerViews(View root, ArrayList<View> all, int barTop, String tab) {
        StringBuilder out = new StringBuilder(tab + ", barra y=" + barTop + "\n");
        int[] at = new int[2];
        for (View v : all) {
            if (v.getWidth() < root.getWidth() * 0.9f || out.length() > 3000) continue;
            v.getLocationInWindow(at);
            int end = at[1] + v.getHeight();
            if (end < barTop - 120) continue;
            ViewGroup.LayoutParams p = v.getLayoutParams();
            out.append(v.getClass().getName()).append(" y=").append(at[1]).append(" fin=").append(end)
               .append(" pad=").append(v.getPaddingBottom()).append(" mb=")
               .append(p instanceof ViewGroup.MarginLayoutParams ? ((ViewGroup.MarginLayoutParams) p).bottomMargin : 0)
               .append(v.getBackground() != null ? " fondo" : "").append(" en ")
               .append(v.getParent().getClass().getSimpleName()).append('\n');
        }
        lower = out.toString();
    }

    /** TikTok pone bajo sus listas un separador del alto de la barra: sin él, la lista pasa por debajo. */
    private static void reachBottom(View root, ArrayList<View> all, int barHeight) {
        int barTop = feedBottom + (int) (LIFT_DP * root.getResources().getDisplayMetrics().density);
        int[] at = new int[2];
        for (View v : all) {
            if (v.getWidth() < root.getWidth() * 0.9f) continue;
            v.getLocationInWindow(at);
            if (v.getParent() instanceof android.widget.LinearLayout
                    && ((android.widget.LinearLayout) v.getParent()).getOrientation() == android.widget.LinearLayout.VERTICAL
                    && Math.abs(at[1] - barTop) <= 4 && Math.abs(v.getHeight() - barHeight) <= 4
                    && !hasPager((View) v.getParent())) {
                v.setVisibility(View.GONE);
                continue;
            }
            // La última fila de la lista sigue pudiendo subir por encima de la barra
            if (v.getHeight() < root.getHeight() * 0.4f || v.getPaddingBottom() >= barHeight
                    || Math.abs(at[1] + v.getHeight() - (barTop + barHeight)) > 4) continue;
            for (Class<?> type = v.getClass(); type != null; type = type.getSuperclass()) {
                if (!type.getName().endsWith("RecyclerView")) continue;
                ((ViewGroup) v).setClipToPadding(false);
                v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), barHeight);
                break;
            }
        }
    }

    private static void hideShade(View root, ArrayList<View> all) {
        float d = root.getResources().getDisplayMetrics().density;
        for (View v : all) {
            if (v.getClass() != View.class || v.getBackground() == null || v.getWidth() < root.getWidth() * 0.9f
                    || v.getHeight() < 50 * d || v.getHeight() > 160 * d || !(v.getParent() instanceof View)) continue;
            // El degradado de TikTok va pegado al final de cada página, también en las precargadas
            View page = (View) v.getParent();
            if (page.getHeight() < root.getHeight() * 0.8f || Math.abs(page.getHeight() - v.getBottom()) > 8 * d) continue;
            v.setTransitionAlpha(0f);
        }
    }

    /** Oculta lo que TikTok pone arriba a la izquierda, donde va nuestro botón LIVE. */
    private static void hideLeftEdge(View v, int screen, int from, int to, ArrayList<View> out) {
        if (v.getVisibility() != View.VISIBLE || ours(v)) return;
        if (v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 0) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                hideLeftEdge(((ViewGroup) v).getChildAt(i), screen, from, to, out);
            return;
        }
        Rect r = new Rect();
        if (v.getGlobalVisibleRect(r) && r.centerX() < screen * 0.15f && r.width() < screen * 0.2f
                && r.centerY() > from && r.centerY() < to && v.getHeight() < (to - from) * 1.5f) {
            out.add(v);
            if (label(v).equalsIgnoreCase("LIVE")) liveIcon = v;
        }
    }

    /** La búsqueda tiene un campo de texto arriba; puede abrirse encima del inicio. */
    private static boolean searchOpen(View v, int screen) {
        if (!v.isShown() || ours(v)) return false;
        if (v instanceof EditText && area(v) > 0) {
            int[] at = new int[2];
            v.getLocationInWindow(at);
            return at[1] < screen * 0.15f;
        }
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                if (searchOpen(((ViewGroup) v).getChildAt(i), screen)) return true;
        return false;
    }

    /** Panel de comentarios: su campo de texto o su título "23 comments". */
    private static boolean commentsOpen(View v, int screen) {
        if (!v.isShown() || ours(v)) return false;
        if (v instanceof TextView && area(v) > 0) {
            int[] at = new int[2];
            v.getLocationInWindow(at);
            CharSequence text = ((TextView) v).getText();
            if (at[1] > screen * 0.05f && at[1] < screen * 0.8f && text != null && text.length() < 30
                    && text.toString().replaceAll("\\p{Cf}", "").matches("(?is)\\s*[0-9][0-9.,]*\\s*[km]?\\s*(comments?|comentarios?)\\W{0,4}"))
                return true;
        }
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                if (commentsOpen(((ViewGroup) v).getChildAt(i), screen)) return true;
        return false;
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

    private static boolean searching, finger;
    private static int passes;
    private static boolean home;
    private static final ArrayList<View> drawnMedia = new ArrayList<>();
    private static long scrolled;
    private static final java.util.WeakHashMap<View, FieldSkin> skins = new java.util.WeakHashMap<>();
    private static android.animation.ValueAnimator shrink;
    private static float shrinkTo;

    private static boolean bigVideo(View root) {
        Rect r = new Rect();
        for (View m : media)
            if (m.isShown() && m.getWidth() > root.getWidth() * 0.9f
                    && m.getHeight() * m.getScaleY() > root.getHeight() * 0.65f
                    && m.getGlobalVisibleRect(r) && r.height() > root.getHeight() * 0.3f) return true;
        return false;
    }

    private static boolean bottomInput(View v, int screen) {
        if (!v.isShown() || ours(v)) return false;
        if (v instanceof EditText && area(v) > 0) {
            int[] at = new int[2];
            v.getLocationInWindow(at);
            return at[1] > screen * 0.6f;
        }
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                if (bottomInput(((ViewGroup) v).getChildAt(i), screen)) return true;
        return false;
    }

    /** Glass como fondo del campo de comentario y del buscador de un video abierto. */
    private static final class FieldSkin extends Drawable {
        private final java.lang.ref.WeakReference<View> ref;
        private final Lens lens = new Lens(false);

        FieldSkin(View field) { ref = new java.lang.ref.WeakReference<>(field); }

        /** Separación respecto a los bordes, para que la píldora flote. */
        int sideways, upright;

        @Override public void draw(Canvas canvas) {
            View field = ref.get();
            if (field == null) return;
            int[] at = new int[2];
            field.getLocationInWindow(at);
            if (sideways > 0 && !panelOpen) {
                canvas.save();
                canvas.clipRect(0, 0, field.getWidth(), field.getHeight());
                continuation(canvas, at[0], at[1]);
                canvas.restore();
            }
            canvas.save();
            canvas.translate(sideways, upright);
            lens.draw(canvas, at[0] + sideways, at[1] + upright, field.getWidth() - 2 * sideways,
                    field.getHeight() - 2 * upright, field.getResources().getDisplayMetrics().density);
            canvas.restore();
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static View searchField;
    private static boolean shopping, panelOpen;
    private static String lower = "sin visitar", panel = "sin abrir";

    /** La flecha de volver: el icono a la izquierda del buscador, a su misma altura. */
    private static View backArrow(ArrayList<View> all, float d) {
        if (searchField == null || !searchField.isShown()) return null;
        int[] field = new int[2], at = new int[2];
        searchField.getLocationInWindow(field);
        float middle = field[1] + searchField.getHeight() / 2f;
        for (View v : all) {
            if (!(v instanceof android.widget.ImageView) || area(v) == 0 || v.getWidth() > 64 * d) continue;
            v.getLocationInWindow(at);
            if (at[0] >= 0 && at[0] + v.getWidth() <= field[0] + 8 * d
                    && Math.abs(at[1] + v.getHeight() / 2f - middle) < 20 * d) return v;
        }
        return null;
    }

    /** «Agregar comentario»: la franja de TikTok desaparece y queda una píldora flotante. */
    private static boolean skinComment(View root, ArrayList<View> all) {
        boolean changed = false;
        float d = root.getResources().getDisplayMetrics().density;
        for (View v : all) {
            if (!(v instanceof TextView) || v.getWidth() == 0) continue;
            TextView t = (TextView) v;
            if (!COMMENT.matcher(t.getText() + " " + t.getHint()).find()) continue;
            // La franja es el contenedor más alto que sigue siendo delgado y de lado a lado
            View strip = null;
            for (View up = v; up.getParent() instanceof View; up = (View) up.getParent())
                if (up.getWidth() >= root.getWidth() * 0.97f && up.getHeight() <= 70 * d) strip = up;
            if (strip == null) continue;
            ArrayList<View> inside = new ArrayList<>();
            walk(strip, inside);
            for (View child : inside) {
                // El campo gris de TikTok; los iconos, que son pequeños, se quedan
                if (child == strip || child.getBackground() == null || child.getWidth() < root.getWidth() * 0.8f) continue;
                int l = child.getPaddingLeft(), tp = child.getPaddingTop(), r = child.getPaddingRight(),
                        b = child.getPaddingBottom();
                child.setBackground(null);
                child.setPadding(l, tp, r, b);
                changed = true;
            }
            FieldSkin mine = skins.get(strip);
            if (mine == null) skins.put(strip, mine = new FieldSkin(strip));
            mine.sideways = (int) (11 * d);
            mine.upright = (int) (3 * d);
            if (strip.getBackground() != mine) {
                int l = strip.getPaddingLeft(), tp = strip.getPaddingTop(), r = strip.getPaddingRight(),
                        b = strip.getPaddingBottom();
                strip.setBackground(mine);
                strip.setPadding(l, tp, r, b);
                mine.invalidateSelf();
                changed = true;
            }
            // La línea divisora queda justo en el borde de arriba
            int[] top = new int[2], at = new int[2];
            strip.getLocationInWindow(top);
            for (View line : all) {
                if (line.getHeight() == 0 || line.getHeight() > 2 * d || line.getWidth() < root.getWidth() * 0.9f) continue;
                line.getLocationInWindow(at);
                if (Math.abs(at[1] - top[1]) <= 4 * d) line.setTransitionAlpha(0f);
            }
        }
        return changed;
    }

    /** Devuelve true si vistió un campo nuevo o cambió su altura. */
    private static boolean skinFields(View root, ArrayList<View> all) {
        boolean changed = skinComment(root, all);
        float d = root.getResources().getDisplayMetrics().density;
        for (View v : all) {
            // También la página que está entrando, aunque todavía no se vea
            if (!(v instanceof TextView) || v.getWidth() == 0) continue;
            TextView t = (TextView) v;
            if (!RELATED.matcher(t.getText() + " " + t.getHint()).find()) continue;
            View field = v;
            while (field != null && field.getBackground() == null && field.getParent() instanceof View)
                field = (View) field.getParent();
            if (field == null || field.getHeight() > 70 * d || field.getWidth() < root.getWidth() * 0.6f) continue;
            if (area(field) > 0) searchField = field;
            ViewGroup.LayoutParams size = field.getLayoutParams();
            if (field.getHeight() > 0 && size.height != (int) (40 * d)) {
                size.height = (int) (40 * d);
                field.setLayoutParams(size);
            }
            FieldSkin mine = skins.get(field);
            if (mine == null) skins.put(field, mine = new FieldSkin(field));
            if (field.getBackground() != mine) {
                int l = field.getPaddingLeft(), tp = field.getPaddingTop(), r = field.getPaddingRight(),
                        b = field.getPaddingBottom();
                field.setBackground(mine);
                field.setPadding(l, tp, r, b);
                mine.invalidateSelf();
                changed = true;
            }
        }
        return changed;
    }

    /** La página que termina donde empieza la barra; nunca una que contenga la barra. */
    private static View pageBehind(View bar, View root) {
        for (View v = bar; v.getParent() instanceof ViewGroup; v = (View) v.getParent()) {
            ViewGroup p = (ViewGroup) v.getParent();
            for (int i = p.indexOfChild(v) - 1; i >= 0; i--) {
                View s = p.getChildAt(i);
                if (!ours(s) && s.isShown() && s.getAlpha() > 0 && s.getWidth() >= root.getWidth() * 0.9f
                        && s.getHeight() >= root.getHeight() * 0.6f) return s;
            }
        }
        return null;
    }

    private static void shrink(float to) {
        if (skin == null || shrinkTo == to) return;
        shrinkTo = to;
        if (shrink != null) shrink.cancel();
        final NavSkin target = skin;
        shrink = android.animation.ValueAnimator.ofFloat(target.small, to);
        shrink.setDuration(260);
        shrink.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        shrink.addUpdateListener(a -> {
            target.small = (float) a.getAnimatedValue();
            target.arrange();
            target.invalidateSelf();
        });
        shrink.start();
    }

    /** Observa el dedo sin consumir nada: pasa todo al receptor original de la ventana. */
    /** True solo si entró otra página o TikTok repuso el fondo de un campo ya vestido. */
    private static boolean stale(long[] last) {
        long pages = 0;
        if (pager != null)
            for (int i = 0; i < pager.getChildCount(); i++)
                pages = pages * 31 + System.identityHashCode(pager.getChildAt(i));
        boolean changed = pages != last[2];
        last[2] = pages;
        for (java.util.Map.Entry<View, FieldSkin> e : skins.entrySet())
            changed |= e.getKey().isAttachedToWindow() && e.getKey().getBackground() != e.getValue();
        return changed;
    }

    private static void watchScroll(Activity activity, View root) {
        final Window.Callback original = activity.getWindow().getCallback();
        if (original == null) return;
        final float[] last = new float[2];
        final float slop = 10 * root.getResources().getDisplayMetrics().density;
        final Runnable rest = new Runnable() {
            @Override public void run() {
                if (finger || android.os.SystemClock.uptimeMillis() - scrolled < 450) root.postDelayed(this, 200);
                else shrink(0);
            }
        };
        root.getViewTreeObserver().addOnScrollChangedListener(() -> scrolled = android.os.SystemClock.uptimeMillis());
        Window.Callback watcher = (Window.Callback) java.lang.reflect.Proxy.newProxyInstance(
                GramGlassPill.class.getClassLoader(), new Class<?>[] {Window.Callback.class}, (proxy, method, args) -> {
                    if (method.getName().equals("dispatchTouchEvent")) {
                        MotionEvent e = (MotionEvent) args[0];
                        int action = e.getActionMasked();
                        if (action == MotionEvent.ACTION_DOWN) {
                            last[0] = e.getRawY();
                            last[1] = e.getRawX();
                        }
                        finger = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL;
                        float dy = e.getRawY() - last[0];
                        float dx = e.getRawX() - last[1];
                        if (action == MotionEvent.ACTION_MOVE && Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) {
                            last[0] = e.getRawY();
                            last[1] = e.getRawX();
                            shrink(dy < 0 && !home && !bigVideo(root) ? 1 : 0);
                        }
                        root.removeCallbacks(rest);
                        root.postDelayed(rest, 500);
                    }
                    try {
                        return method.invoke(original, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        activity.getWindow().setCallback(watcher);
    }

    /** Guarda cualquier fallo para verlo en el informe. */
    private static void save(Context c, Throwable e) {
        c.getSharedPreferences("gram", 0).edit()
                .putString("error", android.util.Log.getStackTraceString(e)).commit();
    }

    private static void safe(Context c, Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            save(c, e);
        }
    }

    /** Lo llama el parche desde MainActivity.onResume. */
    private static Activity current;
    private static boolean watching;

    /** Los videos abiertos desde Me gusta o la búsqueda viven en otra pantalla. */
    private static void watchActivities(Activity first) {
        if (watching) return;
        watching = true;
        first.getApplication().registerActivityLifecycleCallbacks(new android.app.Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity a) {
                if (a.getClass().getName().endsWith("MainActivity")) return;
                // Tiendas y directos tienen su propio diseño
                if (a.getClass().getName().matches("(?i).*(shop|commerce|live).*")) return;
                View root = a.getWindow().getDecorView();
                // La búsqueda abre los videos dentro de su propia pantalla, a veces después: se espera a que aparezcan
                root.post(new Runnable() {
                    @Override public void run() {
                        if (a.isDestroyed()) return;
                        if (root.findViewWithTag(TAG) != null || hasPager(root))
                            safe(a.getApplicationContext(), () -> start(a));
                        else root.postDelayed(this, 500);
                    }
                });
            }
            @Override public void onActivityCreated(Activity a, android.os.Bundle state) { }
            @Override public void onActivityStarted(Activity a) { }
            @Override public void onActivityPaused(Activity a) { }
            @Override public void onActivityStopped(Activity a) { }
            @Override public void onActivitySaveInstanceState(Activity a, android.os.Bundle state) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
    }

    private static boolean hasPager(View v) {
        if (v.getVisibility() != View.VISIBLE) return false;
        if (v.getClass().getName().contains("VerticalViewPager")) return true;
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                if (hasPager(((ViewGroup) v).getChildAt(i))) return true;
        return false;
    }

    public static void start(Activity activity) {
        if (android.os.Build.VERSION.SDK_INT < 33) return;
        ViewGroup root = (ViewGroup) activity.getWindow().getDecorView();
        current = activity;
        if (root.findViewWithTag(TAG) != null) {
            // Se vuelve a esta pantalla: sus controles pasan a ser los activos otra vez
            for (int i = 0; i < root.getChildCount(); i++) {
                View child = root.getChildAt(i);
                if (child instanceof Touch) touch = (Touch) child;
                if (child instanceof Menu) menu = (Menu) child;
            }
            pager = null;
            swiping = false;
            skin = null;
            under = null;
            drawnMedia.clear();
            return;
        }
        watchActivities(activity);
        android.content.SharedPreferences saved = activity.getSharedPreferences("gram", 0);
        if (!VERSION.equals(saved.getString("version", null)))
            saved.edit().remove("error").putString("version", VERSION).apply();
        final Context app = activity.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            save(app, error);
            if (previous != null) previous.uncaughtException(thread, error);
        });
        float d = root.getResources().getDisplayMetrics().density;
        GramGlassPill top = new GramGlassPill(activity, TOP), search = new GramGlassPill(activity, SEARCH),
                live = new GramGlassPill(activity, LIVE),
                back = new GramGlassPill(activity, BACK);
        top.setTag(TAG);
        media.clear();
        pager = null;
        swiping = false;
        under = null;
        drawnMedia.clear();
        skins.clear();
        skin = null;
        seek = null;
        liveIcon = null;
        root.addView(top, new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.LEFT));
        root.addView(search, new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.LEFT));
        root.addView(live, new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.LEFT));
        root.addView(back, new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.LEFT));
        touch = new Touch(activity);
        root.addView(touch, new FrameLayout.LayoutParams(-1, (int) (52 * d), Gravity.TOP));
        menu = new Menu(activity);
        root.addView(menu, new FrameLayout.LayoutParams(-1, -1));

        watchScroll(activity, root);
        // Antes de cada fotograma: solo se redibuja si el video entregó una imagen o algo se movió
        final long[] last = new long[3];
        final boolean detail = !activity.getClass().getName().endsWith("MainActivity");
        root.getViewTreeObserver().addOnPreDrawListener(() -> {
            if (current != activity) return true;
            // Al pasar de video TikTok repone su buscador: se corrige antes de que llegue a la pantalla
            final boolean[] redo = new boolean[1];
            if (detail && (finger || android.os.SystemClock.uptimeMillis() - scrolled < 900) && stale(last)) safe(app, () -> {
                ArrayList<View> all = new ArrayList<>();
                walk(root, all);
                searchField = null;
                redo[0] = skinFields(root, all);
                View arrow = backArrow(all, root.getResources().getDisplayMetrics().density);
                if (arrow != null && arrow.getAlpha() != 0f) arrow.setAlpha(0f);
            });
            safe(app, () -> {
                for (Card c : cards) if (c.valid()) c.apply(root);
                boolean sliding = swiping;
                trackPager();
                for (Fill f : fills)
                    if (f.video.isAttachedToWindow()) f.record(root);
                if (sliding != swiping) {
                    // La página que entra cuenta desde ya, sin esperar al ciclo de 300 ms
                    refreshMedia(root);
                    last[0] = 0;
                }
                touch.track(!searching || bigVideo(root));
                boolean dirty = false;
                long place = sheet ? 1 : 0;
                int[] at = new int[2];
                for (View m : media) {
                    dirty |= m.isDirty();
                    if (m instanceof TextureView && ((TextureView) m).getSurfaceTexture() != null)
                        place = place * 31 + ((TextureView) m).getSurfaceTexture().getTimestamp();
                    m.getLocationInWindow(at);
                    place = place * 31 + at[0] * 4099L + at[1] * 8191L + (long) (m.getHeight() * m.getScaleY());
                }
                boolean moved = swiping || place != last[0];
                if (dirty || moved) {
                    last[0] = place;
                    if (under != null) under.invalidate();
                    top.glass.invalidate();
                    search.glass.invalidate();
                    live.glass.invalidate();
                }
                if (skin != null && (dirty || moved)) {
                    skin.invalidateSelf();
                }
                if (dirty || moved) for (FieldSkin f : skins.values()) f.invalidateSelf();
                // Sin video: se vuelve a grabar la página solo cuando se desplaza
                if (skin != null && skin.behind != null && scrolled != last[1]) {
                    last[1] = scrolled;
                    skin.recordBehind();
                    skin.invalidateSelf();
                }
            });
            // Con false se repite el fotograma, ya con el campo vestido
            return !redo[0];
        });
        // Como mucho 10 veces por segundo; el ciclo de 300 ms recoge lo que se salte
        final long[] scanned = new long[1];
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            long t = android.os.SystemClock.uptimeMillis();
            if (current != activity || t - scanned[0] < 100) return;
            scanned[0] = t;
            safe(app, () -> {
                ArrayList<View> all = new ArrayList<>();
                walk(root, all);
                scan(root, all);
            });
        });
        root.post(new Runnable() {
            @Override public void run() {
                // Actividad destruida: se detiene. En segundo plano: espera sin trabajar
                if (activity.isDestroyed()) return;
                if (current != activity || root.getWindowVisibility() != View.VISIBLE) {
                    root.postDelayed(this, 300);
                    return;
                }
                safe(app, () -> {
                    ArrayList<View> all = new ArrayList<>();
                    walk(root, all);
                    scan(root, all);
                    update(root, top, search, live, all);
                });
                root.postDelayed(this, 300);
            }
        });
    }
}
