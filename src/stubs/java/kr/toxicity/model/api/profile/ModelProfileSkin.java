/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package kr.toxicity.model.api.profile;

public record ModelProfileSkin(java.net.URI skin, java.net.URI cape, boolean slim, String raw) {
    public static final ModelProfileSkin EMPTY = new ModelProfileSkin(null, null, false, "");
}
