package zes.grh.core.anim;

public interface CloseMotionStrategy {
    MotionStyle getStyle();
    void evaluate(float rawT, float easedP, MotionContext ctx, MotionFrame out);
}
