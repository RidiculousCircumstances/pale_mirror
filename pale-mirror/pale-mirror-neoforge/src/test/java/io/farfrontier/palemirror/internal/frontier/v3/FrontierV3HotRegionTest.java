package io.farfrontier.palemirror.internal.frontier.v3;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import java.util.Set;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3HotRegionTest {
    @Test void disconnectedAreasKeepTheirGapsColdAndDeduplicateNativeTickets() {
        var selection=FrontierV3HotRegionSelection.parse("-1,-1,-1,-1;1600,1600,1600,1600;-1,-1,-1,-1");
        assertEquals(2,selection.core.size());assertEquals(50,selection.full.size());
        assertTrue(selection.contains(-1,-1));assertTrue(selection.contains(100,100));
        assertFalse(selection.contains(50,50));assertFalse(selection.includesHalo(50,50));
        assertTrue(selection.includesHalo(98,98));
    }
    @Test void aggregateCapacityAndMalformedTailAreRefusedBeforeAnyLoading() {
        String fiveLarge=java.util.stream.IntStream.range(0,5).mapToObj(i->(i*1000)+",0,"+(i*1000+255)+",255").collect(java.util.stream.Collectors.joining(";"));
        assertThrows(IllegalArgumentException.class,()->FrontierV3HotRegionSelection.parse(fiveLarge));
        for(var invalid:java.util.List.of("","1,2,3","0,0,0,0;","0,0,0,0;0,0,2147483648,0"))
            assertThrows(IllegalArgumentException.class,()->FrontierV3HotRegionSelection.parse(invalid));
        assertThrows(IllegalArgumentException.class,()->FrontierV3HotRegionSelection.parse("0,0,0,0;".repeat(12)+"0,0,0,0"));
    }
    @Test void negativeCoordinatesUseTheirActualColumnAndNativeHaloCountsAgainstCapacity() {
        var tiny=new FrontierV3HotRegionBounds(-1,-1,-1,-1);
        assertEquals(java.util.List.of(new ChunkPos(-1,-1)),tiny.core());
        assertEquals(25,tiny.full().size());assertTrue(tiny.contains(-1,-1));assertFalse(tiny.contains(0,0));
        assertTrue(tiny.includesHalo(1,1));assertFalse(tiny.includesHalo(2,1));
        assertThrows(IllegalArgumentException.class,()->new FrontierV3HotRegionBounds(0,0,1599,0),"100 requested columns still require520FULL columns");
        assertThrows(IllegalArgumentException.class,()->new FrontierV3HotRegionBounds(Integer.MIN_VALUE,0,Integer.MAX_VALUE,0));
        assertThrows(IllegalArgumentException.class,()->new FrontierV3HotRegionBounds(1,0,0,0));
    }
    @Test void manualDemandDoesNotForgeAPlayerAndCannotMakeAnUnreadyChunkRunnable() {
        var none=Set.<java.util.UUID>of();
        assertFalse(new FrontierV3SceneDemand.Snapshot(true,none,false).active());
        var manual=new FrontierV3SceneDemand.Snapshot(true,none,true);
        assertTrue(manual.active());assertTrue(manual.observerIds().isEmpty());
        assertFalse(new FrontierV3SceneDemand.Snapshot(false,none,true).active());
        assertTrue(new FrontierV3PhysicalDemand.Readiness(true,false,true,0,0,true).runnable());
        assertFalse(new FrontierV3PhysicalDemand.Readiness(false,false,true,0,0,true).runnable());
        assertFalse(new FrontierV3PhysicalDemand.Readiness(true,false,true,0,0,false).runnable(),"presentation alone cannot permit physical effects");
    }
    @Test void commandAcceptsNamespacedHomeAndRetainsExactBoundsAndExpiryArguments() throws Exception {
        var root=FrontierV3HotRegion.branch().build();
        var home=(ArgumentCommandNode<?,?>)root.getChild("start").getChild("settlement");
        var reader=new StringReader("settlement:1 pale_mirror:frontier_graybox 3488 2272 3647 2415 30");
        assertEquals("settlement:1",home.getType().parse(reader).toString());reader.skipWhitespace();
        var dimension=(ArgumentCommandNode<?,?>)home.getChild("dimension");
        assertEquals("pale_mirror:frontier_graybox",dimension.getType().parse(reader).toString());
        com.mojang.brigadier.tree.CommandNode<?> cursor=dimension;
        for(var name:java.util.List.of("minX","minZ","maxX","maxZ","seconds")) {
            reader.skipWhitespace();var argument=(ArgumentCommandNode<?,?>)cursor.getChild(name);assertNotNull(argument);argument.getType().parse(reader);cursor=argument;
        }
        assertFalse(reader.canRead());assertNotNull(cursor.getCommand());
        var seconds=(ArgumentCommandNode<?,?>)cursor;
        assertThrows(com.mojang.brigadier.exceptions.CommandSyntaxException.class,()->seconds.getType().parse(new StringReader("0")));
        assertThrows(com.mojang.brigadier.exceptions.CommandSyntaxException.class,()->seconds.getType().parse(new StringReader("3601")));
    }
}
