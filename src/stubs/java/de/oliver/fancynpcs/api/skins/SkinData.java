/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package de.oliver.fancynpcs.api.skins;

public class SkinData {
    public boolean hasTexture() { throw new UnsupportedOperationException(); }
    public String getTextureValue() { throw new UnsupportedOperationException(); }
}
