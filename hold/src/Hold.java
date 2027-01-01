import org.bukkit.*; import org.bukkit.entity.*; import org.bukkit.plugin.java.JavaPlugin; import java.lang.reflect.*;
public class Hold extends JavaPlugin {
  public boolean onCommand(org.bukkit.command.CommandSender s,org.bukkit.command.Command c,String l,String[] a){ try {
    Player p=getServer().getOnlinePlayers().iterator().next(); World w=p.getWorld(); int y=w.getHighestBlockYAt(0,0)+1;
    p.setGameMode(GameMode.ADVENTURE); p.teleport(new Location(w,0.5,y,0.5,0f,8f));
    ArmorStand e=w.spawn(new Location(w,0.5,y,4.5,180f,0f),ArmorStand.class,x->{x.setInvisible(true);x.setGravity(false);});
    Class<?> k=getServer().getPluginManager().getPlugin("PHUWMC").getClass().getClassLoader().loadClass("com.phuwmc.core.minigames.hunters.StalkerModel");
    Method pr=k.getDeclaredMethod("problem",String.class); pr.setAccessible(true); System.out.println("HOLD problem=["+pr.invoke(null,"hunter")+"]");
    Method at=k.getDeclaredMethod("attach",Entity.class,String.class,java.util.logging.Logger.class); at.setAccessible(true); Object m=at.invoke(null,e,"hunter",getLogger()); System.out.println("HOLD model="+m);
    Method lo=k.getDeclaredMethod("loop",String.class); lo.setAccessible(true); lo.invoke(m,a.length>0?a[0]:"idle");
  } catch(Throwable t){ System.out.println("HOLD "+t+" "+t.getCause()); t.printStackTrace(); } return true; }
}
