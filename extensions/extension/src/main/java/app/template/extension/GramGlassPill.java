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
        "  half3 c=content.eval(xy+off*density).rgb;\n" +
        "  half l2=dot(c,half3(0.2126,0.7152,0.0722));\n" +
        "  c=mix(half3(l2),c,2.15); c*=1.04; c=(c-0.5)*1.05+0.5;\n" +
        "  c=mix(clamp(c,0.0,1.0), half3(30.0/255.0), 0.26);\n" +
        "  c+=0.07+smoothstep(2.0,0.0,-g)*(0.10+0.30*abs(p.y)/b.y);\n" +
        "  return half4(c,1.0);\n" +
        "}";

    private static final int TOP = 0, BOTTOM = 1, RAIL = 2;
    private static final String TAG = "gram_pill";
    private static Bitmap frame;
    private static long frameAt;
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
        setVisibility(View.GONE);
    }

    /** Copia una sola vez por cuadro el video visible. */
    private static void capture(View root) {
        long now = android.os.SystemClock.uptimeMillis();
        if (busy || now - frameAt < 30) return;
        frameAt = now;
        video = findVideo(root, null);
        if (video == null || video.getWidth() < 3 || video.getHeight() < 3) return;
        int w = video.getWidth() / 3, h = video.getHeight() / 3;
        if (frame == null || frame.getWidth() != w || frame.getHeight() != h)
            frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        if (video instanceof TextureView) {
            if (((TextureView) video).isAvailable()) ((TextureView) video).getBitmap(frame);
        } else if (((SurfaceView) video).getHolder().getSurface().isValid()) {
            busy = true;
            PixelCopy.request((SurfaceView) video, frame, result -> busy = false,
                    new Handler(Looper.getMainLooper()));
        }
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
            canvas.drawColor(0xFF303034);
            capture(getRootView());
            if (frame == null || video == null) return;
            int[] me = new int[2], src = new int[2];
            getLocationInWindow(me);
            video.getLocationInWindow(src);
            boolean inside = src[1] <= me[1] && src[1] + video.getHeight() >= me[1] + getHeight();
            RectF dst;
            if (inside) {
                dst = new RectF(src[0] - me[0], src[1] - me[1],
                        src[0] - me[0] + video.getWidth(), src[1] - me[1] + video.getHeight());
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
                if (mode != RAIL && selected(v)) {
                    paint.setColor(0x38FFFFFF);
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

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (targets.isEmpty()) return false;
            if (e.getAction() != MotionEvent.ACTION_UP) return true;
            if (mode != RAIL) {
                int i = (int) (e.getX() / (getWidth() / (float) targets.size()));
                click(targets.get(Math.max(0, Math.min(i, targets.size() - 1))));
                return true;
            }
            int[] me = new int[2], at = new int[2];
            getLocationInWindow(me);
            for (View v : targets) {
                v.getLocationInWindow(at);
                float y = e.getY() + me[1];
                if (y >= at[1] && y < at[1] + v.getHeight()) {
                    if (!clickDeep(v)) click(v);
                    break;
                }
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

    private static View findVideo(View v, View best) {
        if (!v.isShown()) return best;
        if ((v instanceof TextureView || v instanceof SurfaceView) && area(v) > (best == null ? 0 : area(best)))
            return v;
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                best = findVideo(((ViewGroup) v).getChildAt(i), best);
        return best;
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
        } else if (v instanceof TextView && label(v).matches("[0-9].{0,8}") && area(v) > 0) {
            int[] at = new int[2];
            v.getLocationInWindow(at);
            if (at[0] < root.getWidth() * 0.8f || at[1] < root.getHeight() * 0.3f) return;
            View cell = (View) v.getParent();
            if (cell.getHeight() < root.getHeight() * 0.15f && !out.contains(cell)) out.add(cell);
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

    private static void update(ViewGroup root, GramGlassPill top, GramGlassPill bottom, GramGlassPill side) {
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
        bottom.show(cells);

        ArrayList<View> actions = new ArrayList<>();
        rail(root, root, actions);
        sortBy(actions, 1);
        if (actions.size() < 3) actions.clear();
        if (!actions.isEmpty()) {
            int[] first = new int[2], last = new int[2], base = new int[2];
            actions.get(0).getLocationInWindow(first);
            View end = actions.get(actions.size() - 1);
            end.getLocationInWindow(last);
            root.getLocationInWindow(base);
            int w = (int) (50 * d), pad = (int) (6 * d);
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) side.getLayoutParams();
            int left = first[0] - base[0] + actions.get(0).getWidth() / 2 - w / 2;
            int y = first[1] - base[1] - pad;
            int h = last[1] - first[1] + end.getHeight() + 2 * pad;
            if (p.leftMargin != left || p.topMargin != y || p.height != h) {
                p.width = w;
                p.height = h;
                p.leftMargin = left;
                p.topMargin = y;
                side.setLayoutParams(p);
            }
        }
        side.show(actions);
    }

    /** Lo llama el parche desde MainActivity.onResume. */
    public static void start(Activity activity) {
        if (android.os.Build.VERSION.SDK_INT < 33) return;
        ViewGroup root = (ViewGroup) activity.getWindow().getDecorView();
        if (root.findViewWithTag(TAG) != null) return;
        float d = root.getResources().getDisplayMetrics().density;
        GramGlassPill top = new GramGlassPill(activity, TOP), bottom = new GramGlassPill(activity, BOTTOM),
                side = new GramGlassPill(activity, RAIL);
        top.setTag(TAG);
        FrameLayout.LayoutParams t = new FrameLayout.LayoutParams(-1, (int) (36 * d), Gravity.TOP);
        t.setMargins((int) (48 * d), (int) (45 * d), (int) (52 * d), 0);
        root.addView(top, t);
        FrameLayout.LayoutParams b = new FrameLayout.LayoutParams(-1, (int) (58 * d), Gravity.BOTTOM);
        b.setMargins((int) (18 * d), 0, (int) (18 * d), (int) (18 * d));
        root.addView(bottom, b);
        root.addView(side, new FrameLayout.LayoutParams((int) (50 * d), 1, Gravity.TOP | Gravity.LEFT));
        root.post(new Runnable() {
            @Override public void run() {
                update(root, top, bottom, side);
                root.postDelayed(this, 250);
            }
        });
    }
}
