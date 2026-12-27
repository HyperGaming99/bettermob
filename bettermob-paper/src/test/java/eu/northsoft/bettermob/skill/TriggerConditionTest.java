package eu.northsoft.bettermob.skill;

import eu.northsoft.bettermob.BetterMobPlugin;
import eu.northsoft.bettermob.debug.DebugManager;
import eu.northsoft.bettermob.item.ItemRegistry;
import eu.northsoft.bettermob.mob.MobManager;
import eu.northsoft.bettermob.model.BetterModelHook;
import eu.northsoft.bettermob.model.ModelEngineHook;
import eu.northsoft.bettermob.stats.SkillStats;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class TriggerConditionTest {
    private final LivingEntity mob = mock(LivingEntity.class);
    private final Player player = mock(Player.class);
    private SkillEngine engine;

    @BeforeEach
    void setUp() {
        BetterMobPlugin plugin = mock(BetterMobPlugin.class);
        Server server = mock(Server.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.getPluginManager()).thenReturn(mock(PluginManager.class));
        DebugManager debug = mock(DebugManager.class);
        when(plugin.debug()).thenReturn(debug);
        when(debug.enter(any())).thenReturn((Runnable) () -> { });
        when(plugin.stats()).thenReturn(mock(SkillStats.class));
        engine = new SkillEngine(plugin, mock(SkillRegistry.class), mock(MobManager.class), mock(BetterModelHook.class),
                mock(ModelEngineHook.class), mock(ItemRegistry.class));
        when(mob.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(mob.getHealth()).thenReturn(100.0);
        when(player.getHealth()).thenReturn(5.0);
        when(player.isSneaking()).thenReturn(true);
        when(player.getScoreboardTags()).thenReturn(Set.of());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "?~sneaking         | true",
            "?!~sneaking        | false",
            "?sneaking          | false",
            "?~health{h=<10}    | true",
            "?health{h=<10}     | false",
            "?~hastag{t=marked} | false"})
    void tildeTestsTheTrigger(String condition, boolean stops) {
        SkillContext context = new SkillContext(mob, player, null);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.isOwnedByCurrentRegion(player)).thenReturn(true);
            engine.runSteps(List.of(SkillStep.parse("cancelskill " + condition), SkillStep.parse("gcd{ticks=100}")), context);
        }
        assertEquals(!stops, engine.state().hasActiveGcd(mob.getUniqueId()));
    }
}
