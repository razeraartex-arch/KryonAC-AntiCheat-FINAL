package com.kryonac.kryonAC.checks.combat;

import com.github.retrooper.packetevents.util.Vector3d;

public class VectorPrecisionConverter {
    public static Vector3d convert(Vector3d v) {
        int x = (int)(v.getX()*8000); int y = (int)(v.getY()*8000); int z = (int)(v.getZ()*8000);
        return new Vector3d(x/8000D, y/8000D, z/8000D);
    }
    public static Vector3d convert(com.github.retrooper.packetevents.protocol.player.ClientVersion ver, Vector3d v) { return convert(v); }

}

