/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package de.oliver.fancynpcs.api.actions;

public abstract class NpcAction {
    public NpcAction(String name, boolean requiresValue) { throw new UnsupportedOperationException(); }
    public abstract void execute(de.oliver.fancynpcs.api.actions.executor.ActionExecutionContext context, String value);
    public String getName() { throw new UnsupportedOperationException(); }
    public record NpcActionData(int order, NpcAction action, String value) {
    }
}
