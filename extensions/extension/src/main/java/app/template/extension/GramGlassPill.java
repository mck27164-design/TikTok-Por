package app.template.extension;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import android.graphics.*;
import android.text.Layout;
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
        "    float rim = 1.0 - smoothstep(0.6, 1.3, -sd / density);\n" +
        "    float y = p.y / size.y;\n" +
        "    float light = 0.11 + 0.08 * smoothstep(0.4, 1.0, -y) + 0.03 * smoothstep(0.5, 1.0, y);\n" +
        "    c.rgb = mix(c.rgb, half3(c.a), rim * light);\n" +
        "  }\n" +
        "  return c;\n" +
        "}\n";

    /** Misma curva de sombra en las dos capas: así no hay costura entre video, franja y barra. */
    private static final String SHADE =
        "half shade(float y, float from, float to) {\n" +
        "  float t = clamp((y - from) / (to - from), 0.0, 1.0);\n" +
        "  return mix(1.0, " + "0.28" + ", t * t * (3.0 - 2.0 * t));\n" +
        "}\n" +
        "half noise(float2 p) {\n" +
        "  return (fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453) - 0.5) / 255.0;\n" +
        "}\n";
    /** EDGE desenfoca de forma progresiva el final del video; BELOW continúa sus colores. */
    private static final String EDGE_AGSL =
        "uniform shader img;\n" +
        "uniform shader soft;\n" +
        "uniform float width;\n" +
        "uniform float height;\n" +
        "uniform float band;\n" +
        "uniform float span;\n" +
        "uniform float radius;\n" + SHADE +
        "half4 main(float2 p) {\n" +
        "  if (p.y > height) return img.eval(p);\n" +
        "  float k = clamp((p.y - height + band) / band, 0.0, 1.0);\n" +
        "  if (k <= 0.0) return img.eval(p);\n" +
        "  half3 sum = half3(0.0);\n" +
        "  float r = radius * k * k;\n" +
        "  for (int i = 0; i < 32; i++) {\n" +
        "    float a = float(i) * 2.39996;\n" +
        "    float2 q = p + r * sqrt((float(i) + 0.5) / 32.0) * float2(cos(a), sin(a));\n" +
        "    sum += img.eval(float2(clamp(q.x, 0.5, width - 0.5), min(q.y, height - 0.5))).rgb;\n" +
        "  }\n" +
        "  half3 c = mix(sum / 32.0, soft.eval(p).rgb, smoothstep(0.35, 1.0, k));\n" +
        "  c = c * shade(p.y, height - band, height + span) + noise(p);\n" +
        "  return half4(c, 1.0);\n" +
        "}\n";
    private static final String BELOW_AGSL =
        "uniform shader soft;\n" +
        "uniform float height;\n" +
        "uniform float band;\n" +
        "uniform float span;\n" +
        "uniform float feather;\n" +
        SHADE +
        "half4 main(float2 p) {\n" +
        "  float d = p.y - height;\n" +
        // Solo se estira la zona baja del video: los colores no saltan
        "  float y = d > 0.0 ? height - d * 0.35 : p.y;\n" +
        "  half3 c = soft.eval(float2(p.x, y)).rgb * shade(p.y, height - band, height + span) + noise(p);\n" +
        "  float a = smoothstep(height - feather, height, p.y);\n" +
        "  return half4(c * a, a);\n" +
        "}\n";
    /** Alto del difuminado sobre el video y desenfoque fino antes de pasar al muy borroso. */
    private static final float BAND_DP = 40, SPAN_DP = 130, EDGE_DP = 13, FEATHER_DP = 20;
    /** Ancho de la copia muy borrosa y radio de su desenfoque (más radio = más borroso). */
    private static final int SOFT_W = 45, SOFT_R = 3;
    /** Todo lo de un video, para reutilizar memoria en vez de crearla en cada copia. */
    private static final class Clip {
        Bitmap mid, tiny, soft;
        Canvas toMid, toTiny;
        RuntimeShader edge;
        BitmapShader source;
        int hash, width, height, content;
        Bitmap photo;
    }
    private static final java.util.LinkedHashMap<View, Clip> clips = new java.util.LinkedHashMap<>();
    private static final java.util.WeakHashMap<View, Long> copied = new java.util.WeakHashMap<>();
    private static int[] pixels = new int[0], scratch = new int[0];
    private static RuntimeShader below;
    /** LIGHTEN sobre la franja negra deja el relleno tal cual y no tapa textos ni iconos blancos. */
    private static final Paint belowPaint = new Paint();
    static { if (android.os.Build.VERSION.SDK_INT >= 29) belowPaint.setBlendMode(BlendMode.LIGHTEN); }
    private static final Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** Comentarios abiertos: sin barra de abajo ni relleno. */
    private static boolean sheet;
    private static int tick;

    private static final int TOP = 0, BOTTOM = 1, RAIL = 2, SEARCH = 3, LIVE = 4, FOLLOW = 5;
    /** Vista original de LIVE, a la izquierda. */
    private static View liveIcon;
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
        boolean soften = tick++ % 3 == 0;
        frames.keySet().retainAll(media);
        for (java.util.Iterator<View> it = clips.keySet().iterator(); it.hasNext(); ) {
            View old = it.next();
            if (media.contains(old)) continue;
            old.setRenderEffect(null);
            it.remove();
        }
        for (View m : media) {
            if (m instanceof ImageView) {
                if (!sheet) photo((ImageView) m, root, now);
                continue;
            }
            if (!(m instanceof TextureView) || !((TextureView) m).isAvailable()) continue;
            TextureView v = (TextureView) m;
            int w = Math.max(1, v.getWidth() / 3), h = Math.max(1, v.getHeight() / 3);
            Bitmap b = frames.get(v);
            boolean fresh = b == null || b.getWidth() != w || b.getHeight() != h;
            // Los videos precargados fuera de pantalla se copian solo de vez en cuando
            Long last = copied.get(v);
            if (!fresh && last != null && now - last < 500 && area(v) == 0) continue;
            if (fresh) {
                b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                frames.put(v, b);
            }
            v.getBitmap(b);
            copied.put(v, now);
            if (sheet) continue;
            if (isWide(v, root)) {
                if (soften || !clips.containsKey(v)) fadeBottom(v, b, v.getHeight(), root);
            } else if (clips.remove(v) != null) v.setRenderEffect(null);
        }
        status = "v11, videos: " + frames.size() + ", medios: " + media.size() + ", rellenos: " + clips.size() + ", comentarios: " + sheet;
    }

    /** Fotos: se dibujan en pequeño y se busca dónde termina la imagen. */
    private static void photo(ImageView v, View root, long now) {
        Long last = copied.get(v);
        if ((last != null && now - last < 300) || !isWide(v, root)) return;
        copied.put(v, now);
        int w = Math.max(1, v.getWidth() / 4), h = Math.max(1, v.getHeight() / 4);
        Clip old = clips.get(v);
        Bitmap b = old != null && old.photo != null && old.photo.getWidth() == w && old.photo.getHeight() == h
                ? old.photo : Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(0);
        try {
            Canvas canvas = new Canvas(b);
            canvas.scale(w / (float) v.getWidth(), h / (float) v.getHeight());
            v.draw(canvas);
        } catch (RuntimeException e) {
            return; // imagen que solo vive en la GPU: se queda sin relleno
        }
        int rows = h;
        while (rows > 0 && Color.alpha(b.getPixel(w / 4, rows - 1)) < 250
                && Color.alpha(b.getPixel(w / 2, rows - 1)) < 250) rows--;
        if (rows < h / 4) return;
        int content = rows == h ? v.getHeight() : rows * v.getHeight() / h;
        fadeBottom(v, rows == h ? b : Bitmap.createBitmap(b, 0, 0, w, rows), content, root);
        Clip clip = clips.get(v);
        if (clip != null) clip.photo = b;
    }

    private static boolean isWide(View v, View root) {
        return v.getWidth() * v.getScaleX() > root.getWidth() * 0.9f
                && v.getHeight() * v.getScaleY() > root.getHeight() * 0.3f;
    }

    /** Videos que dejan franja negra debajo. Por tamaño, no por posición: vale al deslizar. */
    private static boolean leavesGap(View v, View root) {
        Clip c = clips.get(v);
        return leavesGap(v, c == null ? v.getHeight() : c.content, root);
    }

    private static boolean leavesGap(View v, int content, View root) {
        float shown = content * v.getScaleY();
        return v.getWidth() * v.getScaleX() > root.getWidth() * 0.9f
                && shown > root.getHeight() * 0.65f && shown < root.getHeight() * 0.90f;
    }

    /** Copia diminuta, reflejada un tercio más y desenfocada. Solo rehace el efecto si cambió. */
    private static void fadeBottom(View v, Bitmap frame, int content, View root) {
        Clip c = clips.get(v);
        int w = SOFT_W, h = Math.max(1, frame.getHeight() * SOFT_W / frame.getWidth()), total = h + h / 3;
        if (c == null || c.tiny.getHeight() != h) {
            c = new Clip();
            c.mid = Bitmap.createBitmap(w * 2, h * 2, Bitmap.Config.ARGB_8888);
            c.tiny = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            c.soft = Bitmap.createBitmap(w, total, Bitmap.Config.ARGB_8888);
            c.toMid = new Canvas(c.mid);
            c.toTiny = new Canvas(c.tiny);
            c.edge = new RuntimeShader(EDGE_AGSL);
            clips.put(v, c);
        }
        c.toMid.drawBitmap(frame, null, new Rect(0, 0, w * 2, h * 2), smooth);
        c.toTiny.drawBitmap(c.mid, null, new Rect(0, 0, w, h), smooth);
        if (pixels.length < w * total) {
            pixels = new int[w * total];
            scratch = new int[w * total];
        }
        c.tiny.getPixels(pixels, 0, w, 0, 0, w, h);
        int hash = 1;
        for (int i = 0; i < w * h; i++) hash = 31 * hash + pixels[i];
        if (hash == c.hash && v.getWidth() == c.width && content == c.height) return; // pausado
        c.hash = hash;
        c.width = v.getWidth();
        c.height = content;
        c.content = content;

        for (int y = h; y < total; y++) System.arraycopy(pixels, (2 * h - 1 - y) * w, pixels, y * w, w);
        for (int pass = 0; pass < 2; pass++) {
            box(pixels, scratch, w, total, 1, w);
            box(scratch, pixels, total, w, w, 1);
        }
        c.soft.setPixels(pixels, 0, w, 0, 0, w, total);

        c.source = new BitmapShader(c.soft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix size = new Matrix();
        size.setScale(v.getWidth() / (float) w, content / (float) h);
        c.source.setLocalMatrix(size);
        c.source.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);

        float dp = root.getResources().getDisplayMetrics().density;
        c.edge.setFloatUniform("width", v.getWidth());
        c.edge.setFloatUniform("height", content);
        c.edge.setFloatUniform("band", BAND_DP * dp);
        c.edge.setFloatUniform("span", SPAN_DP * dp);
        c.edge.setFloatUniform("radius", EDGE_DP * dp);
        c.edge.setInputShader("soft", c.source);
        // El difuminado sobre el video solo si deja franja; si no, solo se usa detrás de la barra
        v.setRenderEffect(leavesGap(v, content, root) ? RenderEffect.createRuntimeShaderEffect(c.edge, "img") : null);
    }

    private static void box(int[] in, int[] out, int length, int lines, int step, int lineStep) {
        for (int l = 0; l < lines; l++)
            for (int i = 0; i < length; i++) {
                int r = 0, g = 0, b = 0;
                for (int d = -SOFT_R; d <= SOFT_R; d++) {
                    int c = in[l * lineStep + Math.max(0, Math.min(length - 1, i + d)) * step];
                    r += (c >> 16) & 255; g += (c >> 8) & 255; b += c & 255;
                }
                int n = 2 * SOFT_R + 1;
                out[l * lineStep + i * step] = Color.rgb(r / n, g / n, b / n);
            }
    }

    private static void clearEffects() {
        for (View v : clips.keySet()) v.setRenderEffect(null);
        clips.clear();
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

    /** Dibuja el relleno de cada video en las coordenadas del lienzo de la vista "on". */
    private static void drawMirrors(Canvas canvas, View on) {
        if (sheet) return;
        View root = on.getRootView();
        int[] me = new int[2], at = new int[2], base = new int[2];
        on.getLocationInWindow(me);
        root.getLocationInWindow(base);
        float screen = base[1] + root.getHeight();
        // ¿Hay algún video pasando por detrás del borde de la barra?
        boolean covered = false;
        for (View v : clips.keySet()) {
            v.getLocationInWindow(at);
            covered |= at[1] < feedBottom - 2 && at[1] + clips.get(v).content * v.getScaleY() >= feedBottom - 2;
        }
        for (View v : media) {
            Clip c = clips.get(v);
            if (c == null || c.source == null || area(v) == 0) continue;
            v.getLocationInWindow(at);
            int left = at[0], top = at[1];
            if (top >= feedBottom - 2 || left >= base[0] + root.getWidth() || left + v.getWidth() <= base[0])
                continue;
            float end = top + c.content * v.getScaleY();
            // Si el video llega a la barra, el relleno nace en el borde de la barra
            boolean reaches = end >= feedBottom - 2;
            if (!reaches && !leavesGap(v, root)) continue;
            float from = reaches ? feedBottom : end;
            float bottom = screen;
            if (!reaches) {
                float page = pageBottom(v);
                if (covered && page < feedBottom - 2) bottom = Math.min(page, screen);
                for (View next : media) {
                    next.getLocationInWindow(at);
                    if (next != v && at[1] > end - 2 && at[1] < feedBottom - 2) bottom = Math.min(bottom, at[1]);
                }
            }
            float height = (from - top) / v.getScaleY(), len = (bottom - from) / v.getScaleY();
            if (len <= 1 || height <= 1) continue;
            if (below == null) below = new RuntimeShader(BELOW_AGSL);
            below.setFloatUniform("height", height);
            // Si el video llega a la barra no se oscureció arriba: la sombra empieza en la barra
            below.setFloatUniform("band", reaches ? 0f : BAND_DP * root.getResources().getDisplayMetrics().density);
            below.setFloatUniform("span", SPAN_DP * root.getResources().getDisplayMetrics().density);
            float feather = FEATHER_DP * root.getResources().getDisplayMetrics().density / v.getScaleY();
            below.setFloatUniform("feather", feather);
            below.setInputShader("soft", c.source);
            belowPaint.setShader(below);
            canvas.save();
            canvas.translate(left - me[0], top - me[1]);
            canvas.scale(v.getScaleX(), v.getScaleY());
            canvas.drawRect(0, height - feather, v.getWidth(), height + len, belowPaint);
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
        if (!v.isShown() || v.getAlpha() == 0f || ours(v)) return;
        boolean video = v instanceof TextureView && ((TextureView) v).isAvailable();
        boolean photo = v instanceof ImageView && ((ImageView) v).getDrawable() != null
                && v.getWidth() > screen * 0.7f && v.getHeight() > screen * 0.3f;
        // Los videos precargados entran antes de verse: así el efecto ya está al deslizar
        if (video || (photo && area(v) > 0)) out.add(v);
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
            boolean frosted = mode == BOTTOM || mode == RAIL;
            shader.setFloatUniform("thickness", (frosted ? 11 : 9) * dp);
            shader.setFloatUniform("refract_index", 1.5f);
            shader.setFloatUniform("refract_intensity", frosted ? 0.75f : 0.48f);
            // Arriba: gram sin blur. Abajo: gris esmerilado como las referencias
            float a = mode == RAIL ? 0.30f : frosted ? 0.40f : 0.54f;
            float gray = (frosted ? 32f : 30f) / 255f * a;
            shader.setFloatUniform("foreground_color_premultiplied", gray, gray, gray, a);
            ColorMatrix saturation = new ColorMatrix();
            saturation.setSaturation(frosted ? 1.2f : 1.15f);
            RenderEffect backdrop = RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(saturation));
            float blur = (frosted ? 10 : 3.5f) * dp;
            backdrop = RenderEffect.createChainEffect(
                    RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP), backdrop);
            setRenderEffect(RenderEffect.createChainEffect(
                    RenderEffect.createRuntimeShaderEffect(shader, "img"), backdrop));
        }

        private boolean hasBackdrop() {
            Rect pill = new Rect(), other = new Rect();
            if (!getGlobalVisibleRect(pill)) return false;
            for (View v : media) {
                if (!(frames.get(v) != null || v instanceof ImageView) || !v.getGlobalVisibleRect(other)) continue;
                // La barra de abajo queda bajo el video: le basta con que haya relleno
                if (Rect.intersects(pill, other) || ((mode == BOTTOM || mode == RAIL) && !sheet && clips.containsKey(v)))
                    return true;
            }
            return false;
        }

        @Override protected void onDraw(Canvas canvas) {
            if (!hasBackdrop()) {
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
                if (frame != null) canvas.drawBitmap(frame, null, new RectF(0, 0, v.getWidth(), v.getHeight()), smooth);
                else if (v instanceof ImageView) v.draw(canvas);
                canvas.restore();
            }
            canvas.restore();
            if (mode == BOTTOM || mode == RAIL) drawMirrors(canvas, this);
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
                if (mode == BOTTOM && selected(v)) {
                    paint.setColor(0x30FFFFFF);
                    float x = 0, y = 2.5f * dp;
                    canvas.drawRoundRect(pad + i * cell + x, y, pad + (i + 1) * cell - x, getHeight() - y,
                            getHeight(), getHeight(), paint);
                }
                if (mode == TOP) {
                    if (v == current(targets)) drawTitle(canvas, label(current(targets)));
                } else if (mode == SEARCH) {
                    drawSearch(canvas);
                } else if (mode != LIVE) {
                    canvas.save();
                    if (mode == BOTTOM) {
                        float k = Math.min(1f, Math.min(cell / v.getWidth(), getHeight() / (float) v.getHeight()));
                        canvas.translate(pad + (i + 0.5f) * cell - v.getWidth() * k / 2,
                                (getHeight() - v.getHeight() * k) / 2);
                        canvas.scale(k, k);
                    }
                    v.draw(canvas);
                    canvas.restore();
                }
            }
            if (mode == LIVE) drawLive(canvas);
            glass.invalidate();
            postInvalidateDelayed(33);
        }

        private void line(float width) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(width * dp);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(Color.WHITE);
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

        private long down;

        @Override public boolean onTouchEvent(MotionEvent e) {
            if ((targets.isEmpty() && mode != LIVE) || mode == RAIL) return false;
            if (e.getAction() == MotionEvent.ACTION_DOWN) down = e.getEventTime();
            if (e.getAction() != MotionEvent.ACTION_UP) return true;
            if (mode == TOP && e.getEventTime() - down > 700) {
                StringBuilder out = new StringBuilder("Autor/lateral: " + social + "\n");
                texts(getRootView(), getRootView(), out);
                out.append("Video:\n");
                report(getRootView(), out);
                out.append("Grandes:\n");
                large(getRootView(), getRootView(), out);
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
            if (mode == TOP) {
                menu.open(targets, GramGlassPill.this);
            } else if (mode == LIVE) {
                if (!targets.isEmpty() && label(targets.get(0)).equalsIgnoreCase("LIVE")) click(targets.get(0));
                else openLive(getContext());
            } else if (mode == SEARCH) {
                click(targets.get(0));
            } else {
                float pad = mode == BOTTOM ? 3 * dp : 0;
                int i = (int) ((e.getX() - pad) / ((getWidth() - 2 * pad) / targets.size()));
                click(targets.get(Math.max(0, Math.min(i, targets.size() - 1))));
            }
            return true;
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
    private static final java.util.ArrayList<Card> cards = new java.util.ArrayList<>();

    private static boolean ours(View v) {
        return v instanceof GramGlassPill || v instanceof Fade || v instanceof Menu || v instanceof Touch;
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
        String who = info.replaceAll("(['’]s)? profile$", "").replaceAll("^(foto de )?perfil de ", "").trim();
        return who.equals(info) ? "" : who;
    }

    private static boolean matches(View v, String who) {
        if (!(v instanceof TextView)) return false;
        String t = label(v).split("[·\n]")[0].trim().toLowerCase(java.util.Locale.ROOT);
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
        for (ViewParent p = v.getParent(); p instanceof ViewGroup; p = p.getParent()) {
            ViewGroup g = (ViewGroup) p;
            if (g.getClipChildren()) g.setClipChildren(false);
            if (g.getClipToPadding()) g.setClipToPadding(false);
            if (g == page) break;
        }
    }

    /** El bloque de autor de una página: las vistas originales de TikTok, recolocadas. */
    private static final class Card extends android.graphics.drawable.Drawable {
        final View page, item, face, name;
        final String who;
        View plus, badge;
        boolean follow;
        private final float dp;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Card(View page, View item, View face, View name, String who) {
            this.page = page;
            this.item = item;
            this.face = face;
            this.name = name;
            this.who = who;
            dp = name.getResources().getDisplayMetrics().density;
            name.getOverlay().add(this);
        }

        boolean valid() {
            return item.isAttachedToWindow() && name.isAttachedToWindow() && face.isAttachedToWindow()
                    && owner(face).equals(who) && matches(name, who);
        }

        /** El «+» original: su estado dice si todavía se puede seguir. */
        void findPlus() {
            ArrayList<View> inside = new ArrayList<>();
            walk(item, inside);
            View found = null;
            for (View v : inside)
                if (v.getClass().getSimpleName().equals("TuxIconView")) found = v;
            if (found != null) {
                plus = found;
                View p = (View) found.getParent();
                badge = p.getHeight() < item.getHeight() * 0.7f ? p : found;
            }
        }

        private boolean canFollow() {
            if (plus == null || plus.getWidth() == 0) return false;
            for (View v = plus; v != item; v = (View) v.getParent())
                if (v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.05f || !(v.getParent() instanceof View))
                    return false;
            return true;
        }

        /** Se llama antes de cada fotograma: nunca llega a verse en su sitio original. */
        void apply() {
            unclip(item, page);
            unclip(name, page);
            float[] n = spot(name, page, name), f = spot(face, page, item);
            float cy = n[1] + name.getHeight() / 2f - 10 * dp;
            item.setTranslationX(n[0] - f[0]);
            item.setTranslationY(cy - (f[1] + face.getHeight() / 2f));
            name.setTranslationX(face.getWidth() + 10 * dp);
            name.setTranslationY(-10 * dp);
            // transitionAlpha oculta sin tocar el alpha que usa TikTok, así no parpadea
            if (badge != null) badge.setTransitionAlpha(0f);
            boolean now = canFollow();
            if (now != follow) {
                follow = now;
                name.invalidate();
            }
        }

        void restore() {
            item.setTranslationX(0);
            item.setTranslationY(0);
            name.setTranslationX(0);
            name.setTranslationY(0);
            if (badge != null) badge.setTransitionAlpha(1f);
            name.getOverlay().remove(this);
        }

        /** Inicio del botón, en coordenadas del nombre. */
        float buttonLeft() {
            Layout l = ((TextView) name).getLayout();
            float text = l == null ? name.getWidth()
                    : l.getLineWidth(0) + ((TextView) name).getCompoundPaddingLeft()
                            + ((TextView) name).getCompoundPaddingRight();
            return text + 10 * dp;
        }

        float buttonWidth() { return 72 * dp; }

        @Override public void draw(Canvas canvas) {
            if (!follow) return;
            float x = buttonLeft(), cy = name.getHeight() / 2f, h = 28 * dp;
            paint.setColor(0xFFFE2C55); // rojo de TikTok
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
    private static void scan(View root) {
        for (java.util.Iterator<Card> it = cards.iterator(); it.hasNext(); ) {
            Card c = it.next();
            if (c.valid()) {
                c.findPlus();
                continue;
            }
            c.restore();
            it.remove();
        }
        ArrayList<View> all = new ArrayList<>();
        walk(root, all);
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
            ArrayList<View> inside = new ArrayList<>();
            walk(page, inside);
            for (View name : inside) {
                if (!matches(name, who) || name.getWidth() == 0) continue;
                float[] p = spot(name, page, name);
                if (p[0] > root.getWidth() / 2f || p[1] < page.getHeight() * 0.5f) continue;
                english = face.getContentDescription().toString().toLowerCase(java.util.Locale.ROOT)
                        .contains("profile");
                Card card = new Card(page, slot(face, root), face, name, who);
                card.findPlus();
                card.apply();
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
            if (at[1] < window.getHeight() * 0.3f || area(v) == 0 || out.length() > 5000) continue;
            out.append(v.getClass().getSimpleName()).append(' ').append(at[0]).append(',').append(at[1])
               .append(' ').append(v.getWidth()).append('x').append(v.getHeight()).append(" t='")
               .append(label(v)).append("' d='").append(v.getContentDescription()).append("'\n");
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

    private static void large(View v, View root, StringBuilder out) {
        if (!v.isShown() || v instanceof GramGlassPill || v instanceof Fade || out.length() > 5000) return;
        boolean group = v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 0;
        if (!group && v.getWidth() > root.getWidth() * 0.7f && v.getHeight() > root.getHeight() * 0.3f && area(v) > 0) {
            int[] at = new int[2];
            v.getLocationInWindow(at);
            out.append(v.getClass().getName()).append(v instanceof ImageView ? " [img] " : " ")
               .append(v.getWidth()).append('x').append(v.getHeight()).append(" y=").append(at[1]).append('\n');
        }
        if (group)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                large(((ViewGroup) v).getChildAt(i), root, out);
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
            if (zone && v.isShown() && area(v) > 0 && !isInPill(v) && owner(v).isEmpty()) return v;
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

    private static void update(ViewGroup root, GramGlassPill top, GramGlassPill bottom,
            GramGlassPill search, GramGlassPill live) {
        float d = root.getResources().getDisplayMetrics().density;
        if (searchOpen(root, root.getHeight())) {
            ArrayList<View> none = new ArrayList<>();
            top.show(none);
            bottom.show(none);
            search.show(none);
            live.show(none);
            menu.close();
            sheet = true;
            clearEffects();
            media.clear();
            return;
        }
        ArrayList<View> tabs = new ArrayList<>();
        ViewGroup strip = common(find(root, true, "Para ti", "For You"), find(root, true, "Siguiendo", "Following"));
        if (strip != null) collectTabs(strip, tabs);
        sortBy(tabs, 0);
        if (tabs.size() < 2 || tabs.size() > 10) tabs.clear();
        else strip.setAlpha(0f);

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
        sheet = commentsOpen(root, root.getHeight());
        if (sheet) {
            bottom.setVisibility(View.GONE);
            clearEffects();
        }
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
        ArrayList<View> found = new ArrayList<>(), lives = new ArrayList<>();
        int size = (int) (44 * d), side = (int) (14 * d), y = (int) (30 * d);
        if (lupa != null && !tabs.isEmpty() && !(lupa instanceof TextView && ((TextView) lupa).length() > 0) && lupa.getWidth() < 90 * d) {
            found.add(lupa);
            int[] at = new int[2], base = new int[2];
            lupa.getLocationInWindow(at);
            root.getLocationInWindow(base);
            y = at[1] - base[1] + (lupa.getHeight() - size) / 2;
        }
        if (!tabs.isEmpty()) {
            liveIcon = null;
            hideLeftEdge(root, root.getWidth(), y, y + size);
            // Si LIVE es una pestaña más de la tira, su botón sale de ahí
            for (java.util.Iterator<View> it = tabs.iterator(); it.hasNext(); ) {
                View tab = it.next();
                if (!label(tab).equalsIgnoreCase("LIVE")) continue;
                if (liveIcon == null) liveIcon = tab;
                it.remove();
            }
            if (liveIcon != null) lives.add(liveIcon);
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
        top.show(tabs);
    }

    /** El icono de LIVE asomaba por la izquierda de la píldora. */
    private static void hideLeftEdge(View v, int screen, int from, int to) {
        if (!v.isShown() || v instanceof GramGlassPill || v instanceof Fade) return;
        if (v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 0) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                hideLeftEdge(((ViewGroup) v).getChildAt(i), screen, from, to);
            return;
        }
        Rect r = new Rect();
        if (v.getGlobalVisibleRect(r) && r.right <= screen * 0.1f && r.centerY() > from && r.centerY() < to
                && v.getHeight() < (to - from) * 1.5f) {
            v.setAlpha(0f);
            if (liveIcon == null || r.width() * r.height() > area(liveIcon)) liveIcon = v;
        }
    }

    /** La búsqueda tiene un campo de texto arriba; puede abrirse encima del inicio. */
    private static boolean searchOpen(View v, int screen) {
        if (!v.isShown() || v instanceof GramGlassPill) return false;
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
        if (!v.isShown() || v instanceof GramGlassPill) return false;
        if (v instanceof TextView && area(v) > 0) {
            int[] at = new int[2];
            v.getLocationInWindow(at);
            if (v instanceof EditText && at[1] > screen * 0.6f) return true;
            CharSequence text = ((TextView) v).getText();
            if (at[1] > screen * 0.05f && at[1] < screen * 0.8f && text != null && text.length() < 30
                    && text.toString().matches("(?is)\\s*[0-9][0-9.,]*\\s*[km]?\\s*(comments?|comentarios?)\\W{0,4}"))
                return true;
        }
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                if (commentsOpen(((ViewGroup) v).getChildAt(i), screen)) return true;
        return false;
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
                search = new GramGlassPill(activity, SEARCH), live = new GramGlassPill(activity, LIVE);
        top.setTag(TAG);
        FrameLayout.LayoutParams t = new FrameLayout.LayoutParams(-1, (int) (44 * d), Gravity.TOP);
        t.setMargins((int) (10 * d), (int) (30 * d), (int) (58 * d), 0);
        root.addView(top, t);
        FrameLayout.LayoutParams b = new FrameLayout.LayoutParams(-1, (int) (58 * d), Gravity.BOTTOM);
        b.setMargins((int) (18 * d), 0, (int) (18 * d), (int) (18 * d));
        root.addView(bottom, b);
        root.addView(search, new FrameLayout.LayoutParams((int) (44 * d), (int) (44 * d), Gravity.TOP | Gravity.LEFT));
        root.addView(live, new FrameLayout.LayoutParams((int) (44 * d), (int) (44 * d), Gravity.TOP | Gravity.LEFT));
        touch = new Touch(activity);
        root.addView(touch, new FrameLayout.LayoutParams(-1, (int) (52 * d), Gravity.TOP));
        menu = new Menu(activity);
        root.addView(menu, new FrameLayout.LayoutParams(-1, -1));
        final Fade fade = new Fade(activity);
        root.addView(fade, 1, new FrameLayout.LayoutParams(-1, -1));
        final long[] last = new long[1];
        root.getViewTreeObserver().addOnPreDrawListener(() -> {
            for (Card c : cards) if (c.valid()) c.apply();
            touch.track(top.isShown());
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
                live.glass.invalidate();
            }
            return true;
        });
        // Se coloca en cuanto TikTok maqueta una página, antes de dibujarla
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> scan(root));
        root.post(new Runnable() {
            @Override public void run() {
                scan(root);
                update(root, top, bottom, search, live);
                root.postDelayed(this, 250);
            }
        });
        root.post(new Runnable() {
            @Override public void run() {
                if (top.isShown() || bottom.isShown()) {
                    capture(root);
                } else {
                    media.clear();
                    clearEffects();
                }
                fade.invalidate();
                root.postDelayed(this, 33);
            }
        });
    }
}
