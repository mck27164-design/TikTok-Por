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
    private static final String AGSL =
        "uniform shader content; uniform float2 size; uniform float density;\n" +
        "float sdf(float2 p, float2 b, float r){ float2 q=abs(p)-b+r;\n" +
        "  return length(max(q,0.0))+min(max(q.x,q.y),0.0)-r; }\n" +
        "half4 main(float2 xy){\n" +
        "  float2 b=size/(2.0*density); float2 p=xy/density-b; float r=min(b.x,b.y);\n" +
        "  float g=sdf(p,b,r); float2 off=float2(0.0);\n" +
        "  const float m=11.0; const float e=0.5;\n" +
        "  if(g<0.0 && -g<m){\n" +
        "    float d=-g;\n" +
        "    float2 gr=float2(sdf(p+float2(e,0),b,r)-sdf(p-float2(e,0),b,r),\n" +
        "                     sdf(p+float2(0,e),b,r)-sdf(p-float2(0,e),b,r))/(2.0*e);\n" +
        "    float k=max(m-d,0.0)/m;\n" +
        "    float3 n=normalize(float3(gr*k, sqrt(max(0.0,1.0-k*k))));\n" +
        "    float eta=1.0/1.5; float l=1.0-eta*eta*(1.0-n.z*n.z);\n" +
        "    float i=-eta*n.z+sqrt(l);\n" +
        "    float3 t=float3(-i*n.xy, -eta-i*n.z);\n" +
        "    float h=sqrt(max(0.0,d*(2.0*m-d)));\n" +
        "    float j=(h+8.0*m)/max(-t.z,0.001);\n" +
        "    off=clamp(t.xy*j*0.75*smoothstep(0.0,1.8,d), -36.0, 36.0);\n" +
        "  }\n" +
        "  half4 s=content.eval(xy+off*density); if(s.a<0.99) return s;\n" +
        "  half3 c=s.rgb;\n" +
        "  half l2=dot(c,half3(0.2126,0.7152,0.0722));\n" +
        "  c=mix(half3(l2),c,2.15); c*=1.04; c=(c-0.5)*1.05+0.5;\n" +
        "  c=mix(clamp(c,0.0,1.0), half3(30.0/255.0), 0.40);\n" +
        "  float edge=1.0-smoothstep(0.0,1.6,-g);\n" +
        "  c+=edge*(0.085+0.10*abs(p.y)/b.y);\n" +
        "  return half4(c,1.0);\n" +
        "}";

    private static final int TOP = 0, BOTTOM = 1, RAIL = 2, SEARCH = 3;
    private static final String TAG = "gram_pill";
    private static Bitmap frame, back;
    private static String status = "sin intentar";
    private static long filledAt;
    private static boolean busy;
    private static View video;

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

    /** Copia el video visible. Solo reemplaza el cuadro si la copia trae imagen. */
    private static void capture(View root) {
        if (busy) return;
        video = findVideo(root, null);
        if (video == null || video.getWidth() < 3 || video.getHeight() < 3) {
            status = "no se encontró vista de video";
            frame = null;
            return;
        }
        int w = video.getWidth() / 3, h = video.getHeight() / 3;
        if (back == null || back.getWidth() != w || back.getHeight() != h)
            back = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            if (video instanceof TextureView) {
                ((TextureView) video).getBitmap(back);
                accept("TextureView");
            } else {
                busy = true;
                PixelCopy.request((SurfaceView) video, back, result -> {
                    busy = false;
                    if (result == PixelCopy.SUCCESS) accept("SurfaceView");
                    else status = "PixelCopy error " + result;
                }, new Handler(Looper.getMainLooper()));
            }
        } catch (Exception e) {
            busy = false;
            status = e.toString();
        }
    }

    private static void accept(String source) {
        if ((back.getPixel(back.getWidth() / 2, back.getHeight() / 2) >>> 24) == 0) {
            status = source + ": copia vacía";
            return;
        }
        Bitmap old = frame;
        frame = back;
        back = old;
        status = source + ": ok";
    }

    /** Relleno borroso detrás del video: 32x56 px, así que casi no cuesta. */
    private static final class Backdrop extends View {
        private Bitmap small;
        private final Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);

        Backdrop(Context c) { super(c); }

        void set(Bitmap source) {
            Bitmap t = Bitmap.createScaledBitmap(source, 32, 56, true);
            int[] in = new int[32 * 56], out = new int[32 * 56];
            t.getPixels(in, 0, 32, 0, 0, 32, 56);
            for (int y = 0; y < 56; y++)
                for (int x = 0; x < 32; x++) {
                    int r = 0, g = 0, b = 0, n = 0;
                    for (int dy = -2; dy <= 2; dy++)
                        for (int dx = -2; dx <= 2; dx++) {
                            int c = in[Math.max(0, Math.min(55, y + dy)) * 32 + Math.max(0, Math.min(31, x + dx))];
                            r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++;
                        }
                    out[y * 32 + x] = Color.rgb(r / n, g / n, b / n);
                }
            small = Bitmap.createBitmap(out, 32, 56, Bitmap.Config.ARGB_8888);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (small == null) return;
            canvas.drawBitmap(small, null, new Rect(0, 0, getWidth(), getHeight()), smooth);
            canvas.drawColor(0x55000000);
        }
    }

    private static void fill(View root) {
        if (video == null || frame == null || !(video.getParent() instanceof View)) return;
        int[] at = new int[2];
        View v = (View) video.getParent();
        ArrayList<View> path = new ArrayList<>();
        path.add(video);
        while (true) {
            v.getLocationInWindow(at);
            if (v instanceof FrameLayout && at[1] + v.getHeight() >= root.getHeight() * 0.9f) break;
            path.add(v);
            if (!(v.getParent() instanceof View)) return;
            v = (View) v.getParent();
        }
        FrameLayout page = (FrameLayout) v;
        Backdrop back = null;
        for (int i = 0; i < page.getChildCount(); i++)
            if (page.getChildAt(i) instanceof Backdrop) back = (Backdrop) page.getChildAt(i);
        if (back == null) {
            back = new Backdrop(page.getContext());
            page.addView(back, 0, new FrameLayout.LayoutParams(-1, -1));
        }
        for (View p : path)
            if (p != video && p.getBackground() != null) p.getBackground().mutate().setAlpha(0);
        back.set(frame);
    }

    private final class Glass extends View {
        Glass(Context c) { super(c); }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            if (w == 0 || h == 0) return;
            shader.setFloatUniform("size", w, h);
            shader.setFloatUniform("density", dp);
            float radius = Math.max(1f, (3.5f * dp - 0.5f) / 0.57735f);
            setRenderEffect(RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(shader, "content"),
                RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)));
        }

        @Override protected void onDraw(Canvas canvas) {
            if (frame == null || video == null) {
                // Sin copia del video: vidrio translúcido, nunca un gris opaco
                canvas.drawColor(0x661E1E1E);
                return;
            }
            int[] me = new int[2], src = new int[2];
            getLocationInWindow(me);
            video.getLocationInWindow(src);
            float vw = video.getWidth() * video.getScaleX(), vh = video.getHeight() * video.getScaleY();
            boolean inside = src[1] <= me[1] && src[1] + vh >= me[1] + getHeight();
            RectF dst;
            if (inside) {
                dst = new RectF(src[0] - me[0], src[1] - me[1],
                        src[0] - me[0] + vw, src[1] - me[1] + vh);
            } else {
                // Sobre franjas negras: usa el video ampliado a toda la pantalla como fondo
                View r = getRootView();
                float k = Math.max(r.getWidth() / (float) frame.getWidth(), r.getHeight() / (float) frame.getHeight());
                float w = frame.getWidth() * k, h = frame.getHeight() * k;
                float x = (r.getWidth() - w) / 2 - me[0], y = (r.getHeight() - h) / 2 - me[1];
                dst = new RectF(x, y, x + w, y + h);
            }
            canvas.drawBitmap(frame, null, dst, null);
        }
    }

    /** Dibuja el contenido: texto arriba; iconos originales abajo y a la derecha. */
    private final class Items extends View {
        Items(Context c) { super(c); }

        @Override protected void onDraw(Canvas canvas) {
            int n = targets.size();
            float cell = getWidth() / (float) Math.max(1, n);
            int[] me = new int[2], at = new int[2];
            getLocationInWindow(me);
            for (int i = 0; i < n; i++) {
                View v = targets.get(i);
                if (mode <= BOTTOM && selected(v)) {
                    paint.setColor(0x4050A8EB);
                    float in = 3 * dp;
                    canvas.drawRoundRect(i * cell + in, in, (i + 1) * cell - in, getHeight() - in,
                            getHeight(), getHeight(), paint);
                }
                if (mode == TOP) {
                    paint.setColor(selected(v) ? Color.WHITE : 0xCCFFFFFF);
                    paint.setTextAlign(Paint.Align.CENTER);
                    paint.setTextSize(13 * dp);
                    paint.setFakeBoldText(selected(v));
                    String text = label(v);
                    float max = cell - 8 * dp;
                    if (paint.measureText(text) > max) paint.setTextSize(13 * dp * max / paint.measureText(text));
                    canvas.drawText(text, (i + 0.5f) * cell,
                            getHeight() / 2f - (paint.ascent() + paint.descent()) / 2, paint);
                } else {
                    canvas.save();
                    if (mode == BOTTOM) {
                        float k = Math.min(1f, Math.min(cell / v.getWidth(), getHeight() / (float) v.getHeight()));
                        canvas.translate((i + 0.5f) * cell - v.getWidth() * k / 2,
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
            postInvalidateDelayed(33);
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
            } else if (mode == RAIL) {
                int[] me = new int[2];
                getLocationInWindow(me);
                for (View button : targets)
                    if (tap(button, e.getX() + me[0], e.getY() + me[1])) break;
            } else {
                int i = (int) (e.getX() / (getWidth() / (float) targets.size()));
                click(targets.get(Math.max(0, Math.min(i, targets.size() - 1))));
            }
            return true;
        }
    }

    private static boolean tap(View v, float x, float y) {
        int[] at = new int[2];
        v.getLocationInWindow(at);
        if (!v.isShown() || x < at[0] || x > at[0] + v.getWidth() || y < at[1] || y > at[1] + v.getHeight())
            return false;
        if (v instanceof ViewGroup)
            for (int i = ((ViewGroup) v).getChildCount() - 1; i >= 0; i--)
                if (tap(((ViewGroup) v).getChildAt(i), x, y)) return true;
        return v.isClickable() && v.performClick();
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

    private static View findVideo(View v, View best) {
        if (!v.isShown()) return best;
        if ((v instanceof TextureView || v instanceof SurfaceView) && area(v) > (best == null ? 0 : area(best)) && hasImage(v))
            return v;
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                best = findVideo(((ViewGroup) v).getChildAt(i), best);
        return best;
    }

    private static boolean hasImage(View v) {
        if (!(v instanceof TextureView)) return ((SurfaceView) v).getHolder().getSurface().isValid();
        if (!((TextureView) v).isAvailable()) return false;
        Bitmap b = ((TextureView) v).getBitmap(8, 8);
        if (b == null) return false;
        for (int x = 0; x < 8; x++)
            for (int y = 0; y < 8; y++)
                if ((b.getPixel(x, y) >>> 24) > 200) return true;
        return false;
    }

    /** Diagnóstico: mantener presionada la píldora de arriba. */
    private static void report(View v, StringBuilder out) {
        if (v instanceof TextureView || v instanceof SurfaceView)
            out.append(v.getClass().getSimpleName())
               .append(v instanceof TextureView ? " [T] " : " [S] ")
               .append(v.getWidth()).append('x').append(v.getHeight())
               .append(v.isShown() ? " visible " : " oculto ")
               .append(v.isShown() && hasImage(v) ? "con imagen\n" : "sin imagen\n");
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

    /** Me gusta, comentarios, guardar y compartir: icono con número a la derecha. */
    private static void rail(View v, View root, ArrayList<View> out) {
        if (!v.isShown() || v instanceof GramGlassPill) return;
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                rail(((ViewGroup) v).getChildAt(i), root, out);
        } else if (label(v).matches("[0-9].{0,8}") && area(v) > 0) {
            int[] at = new int[2];
            v.getLocationInWindow(at);
            if (at[0] < root.getWidth() * 0.8f || at[1] < root.getHeight() * 0.3f) return;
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

    private static void update(ViewGroup root, GramGlassPill top, GramGlassPill bottom, GramGlassPill side,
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
            int high = 0;
            for (View c : cells) high = Math.max(high, c.getHeight());
            setBounds(bottom, (int) (18 * d), cell[1] - base[1] + (int) (2 * d),
                    root.getWidth() - (int) (36 * d), Math.min(high - (int) (2 * d), (int) (58 * d)));
        }
        bottom.show(cells);
        if (!cells.isEmpty())
            for (View v = bar; v != null && v.getHeight() < root.getHeight() / 5;
                    v = v.getParent() instanceof View ? (View) v.getParent() : null)
                if (v.getBackground() != null) v.getBackground().mutate().setAlpha(0);

        ArrayList<View> counts = new ArrayList<>();
        rail(root, root, counts);
        sortBy(counts, 1);
        View column = counts.size() < 3 ? null : common(counts.get(0), counts.get(counts.size() - 1));
        if (column != null && (column.getWidth() > root.getWidth() * 0.3f
                || column.getHeight() > root.getHeight() * 0.7f)) column = null;
        // Solo los botones con número: el avatar y el disco quedan fuera de la cápsula
        ArrayList<View> buttons = new ArrayList<>();
        if (column != null)
            for (View count : counts) {
                View b = count;
                while (b.getParent() != column && b.getParent() instanceof View) b = (View) b.getParent();
                if (b.getParent() == column && !buttons.contains(b)) buttons.add(b);
            }
        if (buttons.size() < 3) buttons.clear();
        else {
            int[] first = new int[2], last = new int[2], base = new int[2];
            View end = buttons.get(buttons.size() - 1);
            buttons.get(0).getLocationInWindow(first);
            end.getLocationInWindow(last);
            root.getLocationInWindow(base);
            int w = (int) (50 * d);
            setBounds(side, first[0] - base[0] + (buttons.get(0).getWidth() - w) / 2, first[1] - base[1],
                    w, last[1] + end.getHeight() - first[1]);
        }
        side.show(buttons);

        View lupa = find(root, true, "Buscar", "Search");
        ArrayList<View> found = new ArrayList<>();
        if (lupa != null) {
            found.add(lupa);
            place(search, lupa, root, (int) (40 * d), (int) (40 * d));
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
                side = new GramGlassPill(activity, RAIL),
                search = new GramGlassPill(activity, SEARCH);
        top.setTag(TAG);
        FrameLayout.LayoutParams t = new FrameLayout.LayoutParams(-1, (int) (36 * d), Gravity.TOP);
        t.setMargins((int) (10 * d), (int) (34 * d), (int) (58 * d), 0);
        root.addView(top, t);
        FrameLayout.LayoutParams b = new FrameLayout.LayoutParams(-1, (int) (58 * d), Gravity.BOTTOM);
        b.setMargins((int) (18 * d), 0, (int) (18 * d), (int) (18 * d));
        root.addView(bottom, b);
        root.addView(side, new FrameLayout.LayoutParams((int) (50 * d), 1, Gravity.TOP | Gravity.LEFT));
        root.addView(search, new FrameLayout.LayoutParams((int) (40 * d), (int) (40 * d), Gravity.TOP | Gravity.LEFT));
        root.post(new Runnable() {
            @Override public void run() {
                update(root, top, bottom, side, search);
                root.postDelayed(this, 250);
            }
        });
        root.post(new Runnable() {
            @Override public void run() {
                if (top.isShown() || bottom.isShown()) {
                    capture(root);
                    long now = android.os.SystemClock.uptimeMillis();
                    if (now - filledAt > 200) {
                        filledAt = now;
                        fill(root);
                    }
                }
                root.postDelayed(this, 33);
            }
        });
    }
}
