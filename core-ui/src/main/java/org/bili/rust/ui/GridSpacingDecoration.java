package org.bili.rust.ui;

import android.graphics.Rect;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;

/** Tight official-style grid spacing (4-6dp) for home feeds. */
public final class GridSpacingDecoration extends RecyclerView.ItemDecoration {
    private final int spacingPx;

    public GridSpacingDecoration(int spacingPx) {
        this.spacingPx = spacingPx;
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
                               @NonNull RecyclerView parent,
                               @NonNull RecyclerView.State state) {
        RecyclerView.LayoutManager lm = parent.getLayoutManager();
        if (!(lm instanceof androidx.recyclerview.widget.GridLayoutManager)
                && !(lm instanceof StaggeredGridLayoutManager)) {
            return;
        }
        int half = spacingPx / 2;
        outRect.left = half;
        outRect.right = spacingPx - half;
        outRect.top = half;
        outRect.bottom = spacingPx - half;
        if (view.getLayoutParams() instanceof StaggeredGridLayoutManager.LayoutParams) {
            // Staggered spans handle their own column placement; uniform
            // offsets keep the waterfall tight without column math.
        }
    }
}
