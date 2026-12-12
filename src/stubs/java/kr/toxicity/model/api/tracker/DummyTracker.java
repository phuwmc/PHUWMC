/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package kr.toxicity.model.api.tracker;

public final class DummyTracker extends Tracker {
    public void location(kr.toxicity.model.api.platform.PlatformLocation location) { throw new UnsupportedOperationException(); }
    public void spawn(kr.toxicity.model.api.platform.PlatformPlayer player) { throw new UnsupportedOperationException(); }
}
