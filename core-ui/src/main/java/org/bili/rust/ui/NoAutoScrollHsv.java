package org.bili.rust.ui;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.widget.HorizontalScrollView;

/**
 * HorizontalScrollView that suppresses framework focus-driven auto-scroll so
 * a single cancellable {@link MotionHelper#animateHorizontalScroll} animator
 * owns scrolling without fighting an internal OverScroller.
 */
public class NoAutoScrollHsv extends HorizontalScrollView {
    public NoAutoScrollHsv(Context context) {
        super(context);
    }

    public NoAutoScrollHsv(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public NoAutoScrollHsv(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
        return 0;
    }
}
