package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact;
import java.io.*;

/** Shared contact value grammar; native incarnation evidence is encoded separately. */
public final class NavigationContactCodec {
    private NavigationContactCodec() { }
    public static void write(DataOutputStream out, NavigationContact contact) throws IOException {
        out.writeInt(contact.support().x()); out.writeInt(contact.support().y()); out.writeInt(contact.support().z());
        out.writeDouble(contact.x()); out.writeDouble(contact.feetY()); out.writeDouble(contact.z());
    }
    public static NavigationContact read(DataInputStream in) throws IOException {
        return new NavigationContact(SurfaceAnchor.at(in.readInt(), in.readInt(), in.readInt()), in.readDouble(), in.readDouble(), in.readDouble());
    }
}
