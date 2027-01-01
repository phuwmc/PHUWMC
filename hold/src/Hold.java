import org.bukkit.event.*; import org.bukkit.plugin.java.JavaPlugin;
public class Hold extends JavaPlugin implements Listener {
  public void onEnable(){ getServer().getPluginManager().registerEvents(this,this); }
  @EventHandler(priority=EventPriority.LOWEST) public void j(org.bukkit.event.player.PlayerJoinEvent e) throws Exception { System.out.println("HOLD JOIN"); Thread.sleep(6000); System.out.println("HOLD JOINED"); }
  @EventHandler public void r(io.papermc.paper.event.connection.configuration.PlayerConnectionReconfigureEvent e){ System.out.println("HOLD RECONF");
    new Thread(()->{ try{Thread.sleep(5000);}catch(Exception x){} e.getConnection().completeReconfiguration(); }).start(); }
  public boolean onCommand(org.bukkit.command.CommandSender s,org.bukkit.command.Command c,String l,String[] a){ for(var p:getServer().getOnlinePlayers()) p.getConnection().reenterConfiguration(); return true; }
}
