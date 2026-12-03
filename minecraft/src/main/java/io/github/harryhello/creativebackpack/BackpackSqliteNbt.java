package io.github.harryhello.creativebackpack;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

/** Canonical uncompressed NBT for exact, order-independent component identities. */
final class BackpackSqliteNbt {
    private BackpackSqliteNbt() {}

    static byte[] encode(CompoundTag data) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeByte(Tag.TAG_COMPOUND);
            out.writeUTF("");
            writeTag(data, out);
            return bytes.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static void writeTag(Tag tag, DataOutputStream out) throws IOException {
        if (tag instanceof CompoundTag compound) {
            for (String name : compound.getAllKeys().stream().sorted().toList()) {
                var value = compound.get(name);
                out.writeByte(value.getId());
                out.writeUTF(name);
                writeTag(value, out);
            }
            out.writeByte(Tag.TAG_END);
        } else if (tag instanceof ListTag list) {
            out.writeByte(list.isEmpty() ? Tag.TAG_END : list.getFirst().getId());
            out.writeInt(list.size());
            for (var value : list) writeTag(value, out);
        } else tag.write(out);
    }

    static CompoundTag decode(byte[] bytes) throws IOException {
        // Bounds corrupt rows independently; this is not used for network input.
        var accounter = NbtAccounter.create(Math.max(8L * 1024 * 1024, (long) bytes.length * 32));
        return NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes)), accounter);
    }
}
