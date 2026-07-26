package com.kamesuta.pvpscene.highlight.camera;

import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/** Main-thread Bukkit collision adapter used only while generating camera samples. */
public final class BukkitCameraCollisionResolver implements CameraCollisionResolver {
    private int adjustments;

    @Override
    public CameraPoint resolve(CameraPoint camera, CameraPoint lookAt, CameraDefinition.Constraints constraints) {
        World world = Bukkit.getWorld(camera.world());
        if (world == null) return camera;
        Location target = new Location(world, lookAt.x(), lookAt.y(), lookAt.z());
        Location desired = new Location(world, camera.x(), camera.y(), camera.z());
        if (clear(world, target, desired, constraints.collisionClearance())) return camera;
        adjustments++;

        double clearance = constraints.collisionClearance();
        for (double lift : new double[] {clearance * 2, 1.0, 2.0, 4.0}) {
            CameraPoint lifted = new CameraPoint(camera.x(), camera.y() + lift, camera.z(),
                    camera.yaw(), camera.pitch(), camera.world());
            if (clear(world, target, location(world, lifted), clearance)) return orient(lifted, lookAt);
        }
        for (double amount : new double[] {.2, .35, .5, .65}) {
            CameraPoint closer = lerp(camera, lookAt, amount);
            if (clear(world, target, location(world, closer), clearance)) return orient(closer, lookAt);
        }
        CameraPoint overhead = new CameraPoint(lookAt.x() + 3, lookAt.y() + 9,
                lookAt.z() + 3, camera.yaw(), camera.pitch(), camera.world());
        return orient(overhead, lookAt);
    }

    @Override
    public int adjustments() {
        return adjustments;
    }

    private static boolean clear(World world, Location target, Location camera, double clearance) {
        if (camera.getBlock().getType().isSolid()) return false;
        Vector direction = camera.toVector().subtract(target.toVector());
        double distance = direction.length();
        if (distance < .01) return false;
        RayTraceResult hit = world.rayTraceBlocks(target, direction.normalize(),
                Math.max(0, distance - clearance), FluidCollisionMode.NEVER, true);
        return hit == null;
    }

    private static Location location(World world, CameraPoint point) {
        return new Location(world, point.x(), point.y(), point.z());
    }

    private static CameraPoint lerp(CameraPoint from, CameraPoint to, double amount) {
        return new CameraPoint(from.x() + (to.x()-from.x())*amount,
                from.y() + (to.y()-from.y())*amount,
                from.z() + (to.z()-from.z())*amount,
                from.yaw(), from.pitch(), from.world());
    }

    private static CameraPoint orient(CameraPoint camera, CameraPoint target) {
        double dx = target.x()-camera.x(), dy = target.y()-camera.y(), dz = target.z()-camera.z();
        return new CameraPoint(camera.x(), camera.y(), camera.z(),
                (float) Math.toDegrees(Math.atan2(-dx, dz)),
                (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))), camera.world());
    }
}
