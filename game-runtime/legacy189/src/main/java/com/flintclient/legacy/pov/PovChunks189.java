package com.flintclient.legacy.pov;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.packet.s2c.play.WorldChunkS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.WorldChunk;

/**
 * 1.8.9's saved chunk ({@code PovWorld.Chunk.data}): the chunk exactly as a 1.8.9 server sends it in a full chunk packet
 * ({@link WorldChunkS2CPacket#writeChunkData}: the section mask, block states, block light, sky light where the dimension has a
 * sky, biomes), then its block entities' NBT (sign text, skulls, banners...). Read back with the client's own
 * {@code WorldChunk.update}, the very call that loads a chunk packet, so the viewer's chunk is the recorded one bit for bit.
 */
final class PovChunks189 {
	/** 2: the world type's key after the format (a flat world has its horizon and void fog at y 0, not 63). */
	static final int FORMAT = 2;

	private PovChunks189() {
	}

	static byte[] encode(WorldChunk chunk, boolean sky, String worldType) {
		try {
			WorldChunkS2CPacket.ChunkData data = WorldChunkS2CPacket.writeChunkData(chunk, true, sky, 65535);
			ByteArrayOutputStream bytes = new ByteArrayOutputStream(data.bytes.length + 256);
			DataOutputStream out = new DataOutputStream(bytes);
			out.writeByte(FORMAT);
			out.writeUTF(worldType);
			out.writeInt(data.sections);
			out.writeBoolean(sky);
			out.writeInt(data.bytes.length);
			out.write(data.bytes);
			List<BlockEntity> entities = new ArrayList<>(chunk.getBlockEntities().values());
			out.writeInt(entities.size());
			for (BlockEntity be : entities) {
				NbtCompound nbt = new NbtCompound();
				be.writeNbt(nbt);
				NbtIo.write(nbt, out);
			}
			out.flush();
			return bytes.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Loads a saved chunk into the viewer's world; its block entities' NBT is handed back to apply once all chunks are in. */
	static void load(ClientWorld world, int x, int z, byte[] saved, List<NbtCompound> blockEntities) throws IOException {
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(saved));
		int format = in.readUnsignedByte();
		if (format != FORMAT) {
			throw new IOException("chunk format " + format);
		}
		in.readUTF();
		int mask = in.readInt();
		in.readBoolean();
		byte[] payload = new byte[in.readInt()];
		in.readFully(payload);
		world.updateChunk(x, z, true);
		WorldChunk chunk = world.getChunkAt(x, z);
		chunk.update(payload, mask, true);
		int n = in.readInt();
		for (int i = 0; i < n; i++) {
			blockEntities.add(NbtIo.read(in));
		}
	}

	/** The recorded world's type key ("default", "flat"...), from any of its saved chunks. */
	static String worldType(byte[] saved) throws IOException {
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(saved));
		return in.readUnsignedByte() == FORMAT ? in.readUTF() : "default";
	}

	/** As the client applies a block entity update from the server. */
	static void applyBlockEntity(ClientWorld world, NbtCompound nbt) {
		BlockEntity be = world.getBlockEntity(new BlockPos(nbt.getInt("x"), nbt.getInt("y"), nbt.getInt("z")));
		if (be != null) {
			be.readNbt(nbt);
		}
	}
}
