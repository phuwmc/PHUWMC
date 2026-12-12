/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package kr.toxicity.model.api.manager;

public interface ProfileManager extends Manager {
    kr.toxicity.model.api.profile.ModelProfileSkin skin(String rawTextures);
}
