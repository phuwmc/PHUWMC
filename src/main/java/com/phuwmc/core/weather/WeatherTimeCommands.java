package com.phuwmc.core.weather;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/** /setweather and /settime (admins): set the weather or time for every world, kept until changed. */
public final class WeatherTimeCommands {

    private WeatherTimeCommands() {
    }

    public static List<CoreCommand> all(PHUWMCCore plugin, WeatherTimeModule module) {
        return List.of(new SetWeather(plugin, module), new SetTime(plugin, module));
    }

    static final class SetWeather extends CoreCommand {
        private final WeatherTimeModule module;

        SetWeather(PHUWMCCore plugin, WeatherTimeModule module) {
            super(plugin, "setweather", "Set the weather on every world (stays until changed)", List.of(), "weathertime", WeatherTimeModule.ADMIN);
            this.module = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            String w = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            if (w.equals("sun") || w.equals("sunny")) {
                w = "clear";
            } else if (w.equals("storm") || w.equals("thunderstorm")) {
                w = "thunder";
            }
            if (!WeatherTimeModule.WEATHERS.contains(w)) {
                messages().send(sender, "weathertime.weather-usage", Placeholder.unparsed("current", module.weather()));
                return;
            }
            try {
                module.setWeather(w);
                messages().send(sender, "weathertime.weather-set", Placeholder.unparsed("weather", w));
            } catch (IOException e) {
                messages().send(sender, "weathertime.save-failed", Placeholder.unparsed("error", String.valueOf(e.getMessage())));
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? WeatherTimeModule.WEATHERS : List.of();
        }
    }

    static final class SetTime extends CoreCommand {
        private final WeatherTimeModule module;

        SetTime(PHUWMCCore plugin, WeatherTimeModule module) {
            super(plugin, "settime", "Set the time on every world (stays until changed)", List.of(), "weathertime", WeatherTimeModule.ADMIN);
            this.module = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Long t = args.length == 0 ? null : WeatherTimeModule.parseTime(args[0]);
            if (t == null) {
                long now = module.time();
                messages().send(sender, "weathertime.time-usage", Placeholder.unparsed("current", now < 0 ? "cycle" : String.valueOf(now)));
                return;
            }
            try {
                module.setTime(t);
                messages().send(sender, "weathertime.time-set", Placeholder.unparsed("time", t < 0 ? "cycle (normal day and night)" : String.valueOf(t)));
            } catch (IOException e) {
                messages().send(sender, "weathertime.save-failed", Placeholder.unparsed("error", String.valueOf(e.getMessage())));
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? List.of("day", "noon", "sunset", "night", "midnight", "sunrise", "cycle") : List.of();
        }
    }
}
