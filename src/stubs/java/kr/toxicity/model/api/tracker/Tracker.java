/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package kr.toxicity.model.api.tracker;

import kr.toxicity.model.api.animation.AnimationModifier;
import kr.toxicity.model.api.platform.PlatformPlayer;

public abstract class Tracker implements AutoCloseable {
    public boolean isClosed() { throw new UnsupportedOperationException(); }
    public void close() { throw new UnsupportedOperationException(); }
    public boolean remove(PlatformPlayer player) { throw new UnsupportedOperationException(); }
    public boolean isSpawned(PlatformPlayer player) { throw new UnsupportedOperationException(); }
    public boolean animate(String animation, AnimationModifier modifier) { throw new UnsupportedOperationException(); }
    public void scaler(ModelScaler scaler) { throw new UnsupportedOperationException(); }
}
