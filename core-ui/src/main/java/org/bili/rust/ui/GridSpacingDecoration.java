package org.bili.rust.ui;

import android.graphics.Rect;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;

/** Uniform grid/waterfall spacing decoration with full-span header bypass. */
public final class GridSpacingDecoration extends RecyclerView.ItemDecoration {
    private int spacingH;
    private int spacingV;

    public GridSpacingDecoration(int spacingPx) {
        this.spacingH = Math.max(0, spacingPx);
        this.spacingV = Math.max(0, spacingPx);
    }

    public void setSpacingPx(int horizontalPx, int verticalPx) {
        this.spacingH = Math.max(0, horizontalPx);
        this.spacingV = Math.max(0, verticalPx);
    }

    public int getSpacingHorizontalPx() {
        return spacingH;
    }

    public int getSpacingVerticalPx() {
        return spacingV;
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
                               @NonNull RecyclerView parent,
                               @NonNull RecyclerView.State state) {
        RecyclerView.LayoutManager lm = parent.getLayoutManager();
        if (!(lm instanceof GridLayoutManager) && !(lm instanceof StaggeredGridLayoutManager)) {
            return;
        }
        if (view.getLayoutParams() instanceof StaggeredGridLayoutManager.LayoutParams) {
            if (((StaggeredGridLayoutManager.LayoutParams) view.getLayoutParams()).isFullSpan()) {
                outRect.set(0, 0, 0, 0);
                return;
            }
        }
        if (lm instanceof GridLayoutManager) {
            GridLayoutManager glm = (GridLayoutManager) lm;
            int pos = parent.getChildAdapterPosition(view);
            if (pos != RecyclerView.NO_POSITION
                    && glm.getSpanSizeLookup().getSpanSize(pos) == glm.getSpanCount()) {
                outRect.set(0, 0, 0, 0);
                return;
            }
        }
        int halfH = spacingH / 2;
        int halfV = spacingV / 2;
        outRect.left = halfH;
        outRect.right = spacingH - halfH;
        outRect.top = halfV;
        outRect.bottom = spacingV - halfV;
    }
}
