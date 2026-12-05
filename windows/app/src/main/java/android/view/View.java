package android.view;
/** Just enough of android.view.View for the WebView-based extractors. */
public class View {
    public static final int OVER_SCROLL_NEVER = 2, OVER_SCROLL_ALWAYS = 0;
    public static final int IMPORTANT_FOR_ACCESSIBILITY_NO = 2;
    public static final int VISIBLE = 0, INVISIBLE = 4, GONE = 8;
    public static final int LAYER_TYPE_NONE = 0, LAYER_TYPE_SOFTWARE = 1, LAYER_TYPE_HARDWARE = 2;
    private boolean clickable, focusable, focusableTouch, vScroll, hScroll;
    private int overScroll, visibility, importantForA11y; private float alpha = 1f;
    public boolean isClickable() { return clickable; } public void setClickable(boolean v) { clickable = v; }
    public boolean isFocusable() { return focusable; } public void setFocusable(boolean v) { focusable = v; }
    public boolean isFocusableInTouchMode() { return focusableTouch; } public void setFocusableInTouchMode(boolean v) { focusableTouch = v; }
    public boolean isVerticalScrollBarEnabled() { return vScroll; } public void setVerticalScrollBarEnabled(boolean v) { vScroll = v; }
    public boolean isHorizontalScrollBarEnabled() { return hScroll; } public void setHorizontalScrollBarEnabled(boolean v) { hScroll = v; }
    public int getOverScrollMode() { return overScroll; } public void setOverScrollMode(int v) { overScroll = v; }
    public int getVisibility() { return visibility; } public void setVisibility(int v) { visibility = v; }
    public float getAlpha() { return alpha; } public void setAlpha(float a) { alpha = a; }
    public int getImportantForAccessibility() { return importantForA11y; } public void setImportantForAccessibility(int v) { importantForA11y = v; }
    public void setBackgroundColor(int color) {}
    public void setLayerType(int type, Object paint) {}
    public void setLayoutParams(Object params) {}
    public Object getParent() { return null; }
    public boolean post(Runnable r) { javax.swing.SwingUtilities.invokeLater(r); return true; }
    public boolean postDelayed(Runnable r, long ms) { new android.os.Handler(null).postDelayed(r, ms); return true; }
}
