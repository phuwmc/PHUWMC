/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package kr.toxicity.model.api.data.renderer;

public final class ModelRenderer {
    public kr.toxicity.model.api.tracker.DummyTracker create(kr.toxicity.model.api.platform.PlatformLocation location, kr.toxicity.model.api.profile.ModelProfile profile) { throw new UnsupportedOperationException(); }
}
