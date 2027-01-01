import java.lang.reflect.*; import java.util.*; import java.nio.file.*; import java.util.zip.*;
public class T { public static void main(String[] a) throws Exception {
  net.minecraft.SharedConstants.tryDetectVersion();
  var t = net.minecraft.server.packs.PackType.CLIENT_RESOURCES;
  var now = net.minecraft.SharedConstants.getCurrentVersion().packVersion(t); System.out.println("FORMAT " + now);
  Class<?> o = Class.forName("net.minecraft.server.packs.OverlayMetadataSection");
  for (Member m : o.getDeclaredMethods()) System.out.println("M " + m); for (Field f : o.getDeclaredFields()) System.out.println("F " + f);
  Object type = null;
  for (Method m : o.getDeclaredMethods()) if (Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 1 && m.getParameterTypes()[0] == net.minecraft.server.packs.PackType.class) { m.setAccessible(true); type = m.invoke(null, t); System.out.println("used " + m); }
  for (String f : a) { String text; try (ZipFile z = new ZipFile(f)) { text = new String(z.getInputStream(z.getEntry("pack.mcmeta")).readAllBytes()); }
    var json = com.google.gson.JsonParser.parseString(text).getAsJsonObject();
    for (Object ty : new Object[]{type, net.minecraft.server.packs.metadata.pack.PackMetadataSection.forPackType(t)}) {
      var mt = (net.minecraft.server.packs.metadata.MetadataSectionType<?>) ty; var part = json.get(mt.name()); var r = mt.codec().parse(com.mojang.serialization.JsonOps.INSTANCE, part);
      System.out.println("RESULT " + f + " " + mt.name() + " = " + r);
      if (r.result().isPresent() && o.isInstance(r.result().get())) for (Method m : o.getDeclaredMethods()) if (m.getParameterCount() == 1 && !Modifier.isStatic(m.getModifiers()) && m.getReturnType() == List.class) { m.setAccessible(true); System.out.println("RESULT USED OVERLAYS " + m.invoke(r.result().get(), now)); }
    } } } }
