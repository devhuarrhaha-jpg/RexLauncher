package dev.rex.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.entity.Entity;
import java.util.Map;

/** Puts hats, faces, wings and pets on players. */
final class WearLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
    private static boolean ready;

    WearLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent) { super(parent); }

    @Override
    public void submit(PoseStack pose, SubmitNodeCollector out, int light, AvatarRenderState s, float yaw, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        if (s.isInvisible || mc.level == null) return;
        Entity e = mc.level.getEntity(s.id);
        if (e == null) return;
        Map<String, String> worn = Social.worn(e.getUUID());
        if (worn.isEmpty()) return;
        PlayerModel model = getParentModel();
        for (String slot : new String[]{"hat", "face"}) {
            Wear.Item i = Wear.get(worn, slot);
            if (i == null) continue;
            pose.pushPose();
            model.root().translateAndRotate(pose);
            model.getHead().translateAndRotate(pose);
            if (!s.headEquipment.isEmpty()) { // go over the helmet
                if (slot.equals("hat")) pose.translate(0, -1 / 16f, 0);
                else pose.translate(0, 0, -1 / 16f);
            }
            draw(i, pose, out, light, s);
            pose.popPose();
        }
        for (String slot : new String[]{"back", "pet"}) {
            Wear.Item i = Wear.get(worn, slot);
            if (i == null || i.shape() == null) continue;
            pose.pushPose();
            model.root().translateAndRotate(pose);
            model.body.translateAndRotate(pose);
            if (!s.chestEquipment.isEmpty()) {
                if (slot.equals("back")) pose.translate(0, 0, 1 / 16f);
                else pose.translate(0, -1 / 16f, 0);
            }
            draw(i, pose, out, light, s);
            pose.popPose();
        }
    }

    private static void draw(Wear.Item i, PoseStack pose, SubmitNodeCollector out, int light, AvatarRenderState s) {
        Canvas white = Canvas.get("white", 4, 4);
        if (!ready) {
            white.clear(0xFFFFFF);
            white.upload();
            ready = true;
        }
        float t = s.ageInTicks;
        out.submitCustomGeometry(pose, RenderTypes.entityCutoutNoCull(white.id()), (at, buffer) -> i.shape().draw(new Wear.Boxes(at, buffer, light), t, s));
    }
}
