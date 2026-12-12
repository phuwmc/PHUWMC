/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package kr.toxicity.model.api.animation;

import kr.toxicity.model.api.platform.PlatformPlayer;

public record AnimationModifier(int start) {
    public static Builder builder() { throw new UnsupportedOperationException(); }

    public static final class Builder {
        public Builder start(int start) { throw new UnsupportedOperationException(); }
        public Builder end(int end) { throw new UnsupportedOperationException(); }
        public Builder type(AnimationIterator.Type type) { throw new UnsupportedOperationException(); }
        public Builder speed(float speed) { throw new UnsupportedOperationException(); }
        public Builder override(Boolean override) { throw new UnsupportedOperationException(); }
        public Builder player(PlatformPlayer player) { throw new UnsupportedOperationException(); }
        public AnimationModifier build() { throw new UnsupportedOperationException(); }
    }
}
