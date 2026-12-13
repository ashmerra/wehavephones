package com.wehavephones.renderer;

import com.wehavephones.xserver.Drawable;

class RenderableWindow {
    final Drawable content;
    final boolean layered;
    short rootX;
    short rootY;

    public RenderableWindow(Drawable content, int rootX, int rootY, boolean layered) {
        this.content = content;
        this.layered = layered;
        this.rootX = (short) rootX;
        this.rootY = (short) rootY;
    }

    // WindowMaterial forces alpha to one on ordinary windows. Identical
    // quads undergo the same transform and clipping, even with letterboxing.
    boolean hides(RenderableWindow below) {
        return !layered && content != null && below.content != null
                && rootX == below.rootX && rootY == below.rootY
                && content.width == below.content.width && content.height == below.content.height;
    }
}
