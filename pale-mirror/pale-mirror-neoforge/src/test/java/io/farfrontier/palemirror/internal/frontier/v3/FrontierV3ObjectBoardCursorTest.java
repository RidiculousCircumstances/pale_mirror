package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.Revision;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.FrontierObjectBoard;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ObjectBoardCursorTest {

    @Test void durableWorldCatalogueSurvivesBeyondTheFormerLocalWorldBoundAndRejectsCorruption() {
        var tag = new CompoundTag(); tag.putInt("format", 1); var entries = new ListTag();
        for (int i = 0; i < 1313; i++) {
            var row = new CompoundTag(); row.putString("owner", "board:" + i); row.putLong("pos", i);
            row.putString("uuid", "uuid:" + i); row.putBoolean("conflict", false); entries.add(row);
        }
        tag.put("claims", entries);
        var ledger = FrontierV3ObjectBoardLedger.load(tag, null);
        ledger.applied("board:next", 1314, "uuid:next");
        var recovered = FrontierV3ObjectBoardLedger.load(ledger.save(new CompoundTag(), null), null);
        assertEquals(ledger.claim("board:1312"), recovered.claim("board:1312"));
        assertEquals(ledger.claim("board:next"), recovered.claim("board:next"));
        assertThrows(IllegalStateException.class, () -> recovered.applied("board:next", 1315, "uuid:other"));
        entries.add(entries.getCompound(0).copy());
        assertThrows(IllegalStateException.class, () -> FrontierV3ObjectBoardLedger.load(tag, null));
    }
    private static List<FrontierObjectBoard> boards(int relocated) {
        return List.of(board("a", 0), board("b", 0), board("c", relocated));
    }
    private static FrontierObjectBoard board(String owner, int x) {
        return new FrontierObjectBoard(new SubjectId("board:" + owner), new BlockPosition(x, 67, 0),
                FrontierObjectBoard.Tone.SETTLEMENT, "WHEAT FIELD");
    }
}
