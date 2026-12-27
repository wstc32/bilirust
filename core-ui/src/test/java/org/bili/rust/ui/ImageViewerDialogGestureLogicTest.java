package org.bili.rust.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ImageViewerDialogGestureLogicTest {

    private static final float EPS = 0.001f;

    @Test
    public void doubleTapSpecConstants() {
        assertEquals(2.5f, ImageViewerDialog.DOUBLE_TAP_ZOOM, EPS);
        assertTrue(ImageViewerDialog.DOUBLE_TAP_ANIM_MS >= 200L);
        assertTrue(ImageViewerDialog.DOUBLE_TAP_ANIM_MS <= 250L);
    }

    @Test
    public void verticalDismiss_distanceOrFling() {
        float threshold = 120f;
        float fling = 800f;
        assertFalse(ImageViewerDialog.shouldDismissVertical(0f, 0f, threshold, fling));
        assertFalse(ImageViewerDialog.shouldDismissVertical(119f, 0f, threshold, fling));
        assertTrue(ImageViewerDialog.shouldDismissVertical(120f, 0f, threshold, fling));
        assertTrue(ImageViewerDialog.shouldDismissVertical(-120f, 0f, threshold, fling));
        assertFalse(ImageViewerDialog.shouldDismissVertical(10f, 799f, threshold, fling));
        assertTrue(ImageViewerDialog.shouldDismissVertical(10f, 800f, threshold, fling));
        assertTrue(ImageViewerDialog.shouldDismissVertical(-5f, -900f, threshold, fling));
    }

    @Test
    public void verticalDismissProgress_clamped() {
        assertEquals(0f, ImageViewerDialog.verticalDismissProgress(0f, 120f), EPS);
        assertEquals(0.5f, ImageViewerDialog.verticalDismissProgress(60f, 120f), EPS);
        assertEquals(0.5f, ImageViewerDialog.verticalDismissProgress(-60f, 120f), EPS);
        assertEquals(1f, ImageViewerDialog.verticalDismissProgress(120f, 120f), EPS);
        assertEquals(1f, ImageViewerDialog.verticalDismissProgress(-300f, 120f), EPS);
        assertEquals(0f, ImageViewerDialog.verticalDismissProgress(50f, 0f), EPS);
    }

    @Test
    public void backgroundAlphaFadesWithProgress() {
        assertEquals(255, ImageViewerDialog.backgroundAlphaForProgress(0f));
        assertEquals(128, ImageViewerDialog.backgroundAlphaForProgress(0.5f));
        assertEquals(0, ImageViewerDialog.backgroundAlphaForProgress(1f));
        assertEquals(0, ImageViewerDialog.backgroundAlphaForProgress(2f));
        assertEquals(255, ImageViewerDialog.backgroundAlphaForProgress(-1f));
    }

    @Test
    public void directionArbitration_requiresClearVerticalDominance() {
        float slop = 10f;
        assertEquals(ImageViewerDialog.DIR_UNDECIDED,
                ImageViewerDialog.decideDragDirection(5f, 5f, slop));
        assertEquals(ImageViewerDialog.DIR_HORIZONTAL,
                ImageViewerDialog.decideDragDirection(20f, 10f, slop));
        // 1.1x vertical is NOT enough (needs > 1.2x)
        assertEquals(ImageViewerDialog.DIR_HORIZONTAL,
                ImageViewerDialog.decideDragDirection(20f, 22f, slop));
        // 1.3x vertical locks vertical
        assertEquals(ImageViewerDialog.DIR_VERTICAL,
                ImageViewerDialog.decideDragDirection(10f, 13f, slop));
        assertEquals(ImageViewerDialog.DIR_VERTICAL,
                ImageViewerDialog.decideDragDirection(-10f, -20f, slop));
        assertEquals(ImageViewerDialog.DIR_HORIZONTAL,
                ImageViewerDialog.decideDragDirection(-30f, 5f, slop));
        assertEquals(ImageViewerDialog.DIR_VERTICAL,
                ImageViewerDialog.decideDragDirection(0f, 30f, slop));
    }

    @Test
    public void clampOffsets_centersAxisSmallerThanView() {
        // Image 200x100 in 1000x800 view, off-center -> center both axes.
        float[] off = ImageViewerDialog.clampOffsets(100f, 50f, 300f, 150f,
                0f, 0f, 1000f, 800f);
        assertEquals(300f, off[0], EPS);
        assertEquals(300f, off[1], EPS);
    }

    @Test
    public void clampOffsets_pullsBackEdgeWhenLargerThanView() {
        // Image 1000x1600 in 1000x800 view dragged right (left > viewLeft).
        float[] offRight = ImageViewerDialog.clampOffsets(100f, 100f, 1100f, 1700f,
                0f, 0f, 1000f, 800f);
        assertEquals(-100f, offRight[0], EPS);
        assertEquals(-100f, offRight[1], EPS);

        // Dragged left/up so right < viewRight and bottom < viewBottom.
        float[] offLeft = ImageViewerDialog.clampOffsets(-200f, -900f, 800f, 700f,
                0f, 0f, 1000f, 800f);
        assertEquals(200f, offLeft[0], EPS);
        assertEquals(100f, offLeft[1], EPS);
    }

    @Test
    public void clampOffsets_noChangeWhenInsideBounds() {
        // Image 2000x1600 in 1000x800 view with valid inside overlap.
        float[] off = ImageViewerDialog.clampOffsets(-400f, -300f, 1600f, 1300f,
                0f, 0f, 1000f, 800f);
        assertEquals(0f, off[0], EPS);
        assertEquals(0f, off[1], EPS);
    }

    @Test
    public void clampOffsets_mixedAxesIndependent() {
        // X larger and valid (no shift); Y smaller than view -> center vertically.
        float[] off = ImageViewerDialog.clampOffsets(-100f, 10f, 1100f, 210f,
                0f, 0f, 1000f, 800f);
        assertEquals(0f, off[0], EPS);
        assertEquals(290f, off[1], EPS);
    }
}
