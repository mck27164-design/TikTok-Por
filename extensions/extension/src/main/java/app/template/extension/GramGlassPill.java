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
        "  float2 b=size/(2.0*density); float2 p=xy/density-b; float r=b.y;\n" +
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
        "  c=mix(clamp(c,0.0,1.0), half3(30.0/255.0), 0.28);\n" +
        "  c+=0.05+smoothstep(2.0,0.0,-g)*(0.10+0.30*abs(p.y)/b.y);\n" +
        "  return half4(c,1.0);\n" +
        "}";

    private final float dp = getResources().getDisplayMetrics().density;
    private final RuntimeShader shader = new RuntimeShader(AGSL);

    /** Capa de vidrio: copia el trozo de video que queda detrás. */
    private final class Glass extends View {
        private Bitmap frame;
        private boolean busy;
        private View video;
        private final int[] me = new int[2], src = new int[2];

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
            canvas.drawColor(0xFF1E1E1E);
            if (!busy) video = findVideo(getRootView(), null);
            if (video != null && video.getWidth() > 2 && video.getHeight() > 2) {
                int w = video.getWidth() / 3 + 1, h = video.getHeight() / 3 + 1;
                if (!busy && (frame == null || frame.getWidth() != w || frame.getHeight() != h))
                    frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                if (video instanceof TextureView) {
                    if (((TextureView) video).isAvailable()) ((TextureView) video).getBitmap(frame);
                } else if (!busy && ((SurfaceView) video).getHolder().getSurface().isValid()) {
                    busy = true;
                    PixelCopy.request((SurfaceView) video, frame, result -> busy = false,
                            new Handler(Looper.getMainLooper()));
                }
                getLocationInWindow(me);
                video.getLocationInWindow(src);
                float x = src[0] - me[0], y = src[1] - me[1];
                canvas.drawBitmap(frame, null,
                        new RectF(x, y, x + video.getWidth(), y + video.getHeight()), null);
            }
            postInvalidateDelayed(33); // unos 30 fps
        }
    }

    private final LinearLayout row;
    private final ArrayList<View> targets = new ArrayList<>();

    private GramGlassPill(Context c) {
        super(c);
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), v.getHeight() / 2f);
            }
        });
        addView(new Glass(c), new LayoutParams(-1, -1));
        row = new LinearLayout(c);
        addView(row, new LayoutParams(-1, -1));
        setVisibility(View.GONE);
    }

    /** Copia las pestañas originales (todas) y marca la activa. */
    private void sync(ArrayList<View> now) {
        if (!now.equals(targets)) {
            targets.clear();
            targets.addAll(now);
            row.removeAllViews();
            for (View target : now) {
                TextView t = new TextView(getContext());
                t.setTextColor(Color.WHITE);
                t.setTextSize(12);
                t.setSingleLine();
                t.setGravity(Gravity.CENTER);
                t.setOnClickListener(v -> click(target));
                row.addView(t, new LinearLayout.LayoutParams(0, -1, 1));
            }
        }
        for (int i = 0; i < now.size(); i++) {
            TextView t = (TextView) row.getChildAt(i);
            String label = label(now.get(i));
            t.setText(label.isEmpty() ? "+" : label);
            boolean on = now.get(i).isSelected()
                    || (now.get(i).getParent() instanceof View && ((View) now.get(i).getParent()).isSelected()
                        && ((ViewGroup) now.get(i).getParent()).getChildCount() < 4);
            t.setBackgroundColor(on ? 0x33FFFFFF : 0);
        }
    }

    private static String label(View v) {
        CharSequence c = v instanceof TextView ? ((TextView) v).getText() : v.getContentDescription();
        return c == null ? "" : c.toString().trim();
    }

    /** El video visible con más área en pantalla (no el anterior ni el siguiente). */
    private static View findVideo(View v, View best) {
        if (!v.isShown()) return best;
        if ((v instanceof TextureView || v instanceof SurfaceView) && area(v) > (best == null ? 0 : area(best)))
            return v;
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                best = findVideo(((ViewGroup) v).getChildAt(i), best);
        return best;
    }

    private static int area(View v) {
        Rect r = new Rect();
        return v.getGlobalVisibleRect(r) ? r.width() * r.height() : 0;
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

    /** El contenedor más pequeño que tiene las dos pestañas. */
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
        } else if (area(v) > 0) {
            String l = label(v);
            if (!l.isEmpty() && !l.matches("[0-9+]+")) out.add(v);
        }
    }

    private static void click(View v) {
        while (v != null && !v.performClick())
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
    }

    private static void update(ViewGroup root, GramGlassPill pill, ViewGroup bar) {
        ArrayList<View> items = new ArrayList<>();
        if (bar != null) collect(bar, items);
        items.sort((a, b) -> {
            int[] x = new int[2], y = new int[2];
            a.getLocationInWindow(x);
            b.getLocationInWindow(y);
            return x[0] - y[0];
        });
        if (items.size() < 2 || items.size() > 7) {
            pill.setVisibility(View.GONE);
            return;
        }
        pill.sync(items);
        pill.setVisibility(View.VISIBLE);
        bar.setAlpha(0f);
    }

    private static final String TAG = "gram_pill";

    /** Lo llama el parche desde MainActivity.onResume. */
    public static void start(Activity activity) {
        if (android.os.Build.VERSION.SDK_INT < 33) return;
        ViewGroup root = (ViewGroup) activity.getWindow().getDecorView();
        if (root.findViewWithTag(TAG) != null) return;
        float d = root.getResources().getDisplayMetrics().density;
        GramGlassPill top = new GramGlassPill(activity), bottom = new GramGlassPill(activity);
        top.setTag(TAG);
        // Arriba: casi todo el ancho, dejando la lupa y el icono izquierdo
        FrameLayout.LayoutParams t = new FrameLayout.LayoutParams(-1, (int) (38 * d), Gravity.TOP);
        t.setMargins((int) (48 * d), (int) (44 * d), (int) (52 * d), 0);
        root.addView(top, t);
        FrameLayout.LayoutParams b = new FrameLayout.LayoutParams(-1, (int) (56 * d), Gravity.BOTTOM);
        b.setMargins((int) (12 * d), 0, (int) (12 * d), (int) (18 * d));
        root.addView(bottom, b);
        root.post(new Runnable() {
            @Override public void run() {
                update(root, top, common(find(root, true, "Para ti", "For You"),
                        find(root, true, "Siguiendo", "Following")));
                update(root, bottom, common(find(root, false, "Inicio", "Home"),
                        find(root, false, "Perfil", "Profile")));
                root.postDelayed(this, 500);
            }
        });
    }
}
