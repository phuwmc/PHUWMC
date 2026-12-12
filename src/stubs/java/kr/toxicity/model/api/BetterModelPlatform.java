/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package kr.toxicity.model.api;

public interface BetterModelPlatform {
    <T extends kr.toxicity.model.api.manager.Manager> T manager(Class<T> managerClass);
}
