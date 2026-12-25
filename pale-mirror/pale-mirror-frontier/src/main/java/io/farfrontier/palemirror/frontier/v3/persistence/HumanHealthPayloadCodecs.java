package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;

/** Wire codecs owned by the exact resident-health and settlement-quarantine boundary. */
final class HumanHealthPayloadCodecs {
    private HumanHealthPayloadCodecs() { }

    static PayloadCodec residentTransition() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_health_transition"; }
            @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
                ResidentHealthTransition transition = (ResidentHealthTransition) payload;
                FrontierValueCodec.writeSubject(output, transition.residentId()); output.writeByte(transition.status().wireTag()); output.writeLong(transition.atTick());
            }); }
            @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> {
                var resident = FrontierValueCodec.readSubject(input).value(); int status = input.readUnsignedByte();
                if (status >= ResidentHealthStatus.values().length) throw new IllegalArgumentException("unknown resident health status");
                return new ResidentHealthTransition(resident, FrontierWireTags.require(ResidentHealthStatus.class, status), input.readLong());
            }); }
        };
    }

    static PayloadCodec quarantineTransition() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.settlement_quarantine_transition"; }
            @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
                SettlementQuarantineTransition transition = (SettlementQuarantineTransition) payload;
                FrontierValueCodec.writeSubject(output, transition.settlementId()); output.writeByte(transition.status().wireTag()); output.writeLong(transition.atTick());
            }); }
            @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> {
                var settlement = FrontierValueCodec.readSubject(input).value(); int status = input.readUnsignedByte();
                if (status >= SettlementQuarantineStatus.values().length) throw new IllegalArgumentException("unknown settlement quarantine status");
                return new SettlementQuarantineTransition(settlement, FrontierWireTags.require(SettlementQuarantineStatus.class, status), input.readLong());
            }); }
        };
    }
}
