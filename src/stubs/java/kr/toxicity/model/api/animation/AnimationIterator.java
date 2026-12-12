/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package kr.toxicity.model.api.animation;

public interface AnimationIterator {
    enum Type { PLAY_ONCE, LOOP, HOLD_ON_LAST }
}
