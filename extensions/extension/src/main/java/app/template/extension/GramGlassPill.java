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
        "  c=mix(clamp(c,0.0,1.0), half3(30.0/255.0), 0.40);\n" +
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
            if (video == null || !video.isShown()) video = findVideo(getRootView(), null);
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

    public GramGlassPill(Context c, Runnable paraTi, Runnable siguiendo) {
        super(c);
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), v.getHeight() / 2f);
            }
        });
        addView(new Glass(c), new LayoutParams(-1, -1));
        LinearLayout row = new LinearLayout(c);
        row.addView(tab(c, "Para ti", paraTi), new LinearLayout.LayoutParams(0, -1, 1));
        row.addView(tab(c, "Siguiendo", siguiendo), new LinearLayout.LayoutParams(0, -1, 1));
        addView(row, new LayoutParams(-1, -1));
    }

    private TextView tab(Context c, String text, Runnable action) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        t.setOnClickListener(v -> action.run());
        return t;
    }

    /** El video (Texture o Surface) visible más grande. */
    private static View findVideo(View v, View best) {
        if (!v.isShown()) return best;
        if ((v instanceof TextureView || v instanceof SurfaceView)
                && (best == null || v.getWidth() * v.getHeight() > best.getWidth() * best.getHeight()))
            return v;
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
                best = findVideo(((ViewGroup) v).getChildAt(i), best);
        return best;
    }

    /** Busca una pestaña original por su texto, en la parte de arriba. */
    private static View findTab(View root, String... names) {
        ArrayList<View> found = new ArrayList<>();
        for (String n : names)
            root.findViewsWithText(found, n, View.FIND_VIEWS_WITH_TEXT | View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        int[] at = new int[2];
        for (View v : found) {
            if (v.getParent() != null && isInPill(v)) continue;
            v.getLocationInWindow(at);
            if (v.isShown() && at[1] < root.getHeight() / 5) return v;
        }
        return null;
    }

    private static boolean isInPill(View v) {
        for (ViewParent p = v.getParent(); p != null; p = p.getParent())
            if (p instanceof GramGlassPill) return true;
        return false;
    }

    private static void click(View v) {
        while (v != null && !v.performClick())
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
    }

    private static final String TAG = "gram_pill";

    /** Lo llama el parche desde MainActivity.onResume. */
    public static void start(Activity activity) {
        if (android.os.Build.VERSION.SDK_INT < 33) return;
        ViewGroup root = (ViewGroup) activity.getWindow().getDecorView();
        if (root.findViewWithTag(TAG) != null) return;
        float d = root.getResources().getDisplayMetrics().density;
        View[] tabs = new View[2];
        GramGlassPill pill = new GramGlassPill(activity, () -> click(tabs[0]), () -> click(tabs[1]));
        pill.setTag(TAG);
        pill.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                (int) (200 * d), (int) (34 * d), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = (int) (48 * d);
        root.addView(pill, lp);
        root.post(new Runnable() {
            @Override public void run() {
                tabs[0] = findTab(root, "Para ti", "For You");
                tabs[1] = findTab(root, "Siguiendo", "Following");
                boolean ok = tabs[0] != null && tabs[1] != null;
                if (ok) { tabs[0].setAlpha(0f); tabs[1].setAlpha(0f); }
                pill.setVisibility(ok ? View.VISIBLE : View.GONE);
                root.postDelayed(this, 500);
            }
        });
    }
}
