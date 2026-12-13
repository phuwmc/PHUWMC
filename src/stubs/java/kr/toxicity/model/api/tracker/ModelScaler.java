/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package kr.toxicity.model.api.tracker;

public interface ModelScaler {
    static ModelScaler value(float value) { throw new UnsupportedOperationException(); }
}
