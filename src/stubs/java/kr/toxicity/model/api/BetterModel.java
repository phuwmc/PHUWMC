/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package kr.toxicity.model.api;

public final class BetterModel {
    public static java.util.Optional<kr.toxicity.model.api.data.renderer.ModelRenderer> limb(String name) { throw new UnsupportedOperationException(); }
    public static BetterModelPlatform platform() { throw new UnsupportedOperationException(); }
}
