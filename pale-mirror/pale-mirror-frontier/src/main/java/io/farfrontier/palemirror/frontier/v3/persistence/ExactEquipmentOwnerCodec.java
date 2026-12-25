package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** One current owner envelope. Earlier bare change streams require a fresh world. */
public final class ExactEquipmentOwnerCodec {
    private static final int FORMAT=6,MAX_BYTES=512*1024;
    private ExactEquipmentOwnerCodec() { }
    private interface Writer {void write(DataOutputStream out)throws IOException;}
    private interface Reader<T> {T read(DataInputStream in)throws IOException;}
    private static byte[] write(Writer writer) {
        try {
            var bytes=new ByteArrayOutputStream();try(var out=new DataOutputStream(bytes)){out.writeByte(FORMAT);writer.write(out);}
            if(bytes.size()>MAX_BYTES)throw new IllegalArgumentException("equipment owner envelope size bound");return bytes.toByteArray();
        }catch(IOException failure){throw new UncheckedIOException(failure);}
    }
    private static <T>T read(byte[] bytes,Reader<T> reader) {
        if(bytes.length>MAX_BYTES)throw new IllegalArgumentException("equipment owner envelope size bound");
        try(var in=new DataInputStream(new ByteArrayInputStream(bytes))) {
            if(in.readUnsignedByte()!=FORMAT)throw new IOException("unsupported equipment owner envelope; create a fresh world");
            var result=reader.read(in);if(in.available()!=0)throw new IOException("trailing equipment owner bytes");return result;
        }catch(IOException failure){throw new UncheckedIOException(failure);}
    }
    private static void bytes(DataOutputStream out,byte[] value)throws IOException {out.writeInt(value.length);out.write(value);}
    private static byte[] bytes(DataInputStream in)throws IOException {
        int size=in.readInt();if(size<1 || size>MAX_BYTES || size>in.available())throw new IOException("equipment owner member size bound");return in.readNBytes(size);
    }
    private static void declaration(DataOutputStream out,ExactEquipmentOwnerRecord.Initialized value)throws IOException {
        bytes(out,WorldRegistrationCodec.encode(value.world()));bytes(out,ExactEquipmentCodec.snapshot(value.initial()));
        switch(value.source()) {
            case ExactEquipmentGenesis source->{out.writeByte(1);ExactEquipmentCodec.menuStorage(out,source.warehouse().orElseThrow());}
            case ManufacturedEquipmentOrigin source->{out.writeByte(2);ProductionOutputCodec.manufactured(out,source);}
            case StationEquipmentOrigin source -> { out.writeByte(3); ProductionOutputCodec.station(out, source); }
            case ObservedEquipmentOrigin source -> { out.writeByte(4); ExactEquipmentCodec.menuStorage(out, source.warehouse().orElseThrow()); }
        }
    }
    private static ExactEquipmentOwnerRecord.Initialized declaration(DataInputStream in)throws IOException {
        var world=WorldRegistrationCodec.decode(bytes(in));var initial=ExactEquipmentCodec.snapshot(bytes(in));ExactEquipmentOrigin origin=switch(in.readUnsignedByte()) {
            case 1->{
                var source=ExactEquipmentCodec.menuStorage(in);
                if(!(source instanceof EquipmentContainerMove.Storage))throw new IOException("bootstrap equipment has no declared warehouse source");
                yield new ExactEquipmentGenesis(initial.lastItem(),source.container(),source.surface(),source.custody());
            }
            case 2->ProductionOutputCodec.manufactured(in);
            case 3 -> ProductionOutputCodec.station(in);
            case 4 -> {
                var source = ExactEquipmentCodec.menuStorage(in);
                if (!(source instanceof EquipmentContainerMove.Storage)) throw new IOException("observed equipment requires declared storage");
                yield new ObservedEquipmentOrigin(world, new ExactEquipmentGenesis(initial.lastItem(), source.container(), source.surface(), source.custody()));
            }
            default->throw new IOException("unknown exact equipment creation origin");
        };
        return new ExactEquipmentOwnerRecord.Initialized(world,origin,initial);
    }
    public static byte[] event(ExactEquipmentOwnerRecord value) {
        return write(out->{
            switch(value) {
                case ExactEquipmentOwnerRecord.Initialized initialized->{out.writeByte(1);declaration(out,initialized);}
                case ExactEquipmentOwnerRecord.Changed changed->{out.writeByte(2);bytes(out,ExactEquipmentCodec.event(changed.change()));}
            }
        });
    }
    public static ExactEquipmentOwnerRecord event(byte[] bytes) {
        return read(bytes,in->switch(in.readUnsignedByte()) {
            case 1->declaration(in);case 2->new ExactEquipmentOwnerRecord.Changed(ExactEquipmentCodec.event(bytes(in)));
            default->throw new IOException("unknown equipment owner record kind");
        });
    }
    public static byte[] snapshot(ExactEquipmentOwnerRecord.State state) {
        return write(out->{
            out.writeBoolean(state.declaration().isPresent());
            if(state.declaration().isPresent()){declaration(out,state.declaration().orElseThrow());bytes(out,ExactEquipmentCodec.snapshot(state.equipment().orElseThrow()));}
        });
    }
    public static ExactEquipmentOwnerRecord.State snapshot(byte[] bytes) {
        return read(bytes,in->in.readBoolean()?new ExactEquipmentOwnerRecord.State(Optional.of(declaration(in)),Optional.of(ExactEquipmentCodec.snapshot(bytes(in))))
                :ExactEquipmentOwnerRecord.State.empty());
    }
}
