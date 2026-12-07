/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package com.sk89q.worldguard.protection;

public interface ApplicableRegionSet extends Iterable<com.sk89q.worldguard.protection.regions.ProtectedRegion> {
    com.sk89q.worldguard.protection.flags.StateFlag.State queryState(
            com.sk89q.worldguard.protection.association.RegionAssociable subject,
            com.sk89q.worldguard.protection.flags.StateFlag... flags);
}
