package com.kamesuta.pvpscene.highlight.replay;

import static org.junit.jupiter.api.Assertions.*;
import com.kamesuta.pvpscene.highlight.camera.*;
import java.util.*;
import me.jumper251.replay.replaysystem.data.*;
import me.jumper251.replay.replaysystem.data.types.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Disabled;

@Disabled("AdvancedReplay ReplayData initialises its server ConfigManager; covered by Paper integration test")
class HighlightReplayComposerTest {
 @Test void rebasesWithoutMutatingSourceAndAddsCamera() {
  ReplayData source=new ReplayData(); source.setDuration(300);
  source.getActions().put(8,new ArrayList<>(List.of(new ActionData(8,ActionType.SPAWN,"p",spawn()))));
  source.getActions().put(10,new ArrayList<>(List.of(new ActionData(10,ActionType.PACKET,"p",new MovingData(1,64,1,0,0)))));
  source.getActions().put(100,new ArrayList<>(List.of(new ActionData(100,ActionType.PACKET,"p",new MovingData(2,64,2,0,0)))));
  int original=source.getActions().size();
  List<CameraPoint> cameraPoints=new ArrayList<>();
  for(int i=0;i<200;i++)cameraPoints.add(new CameraPoint(0,70,0,0,0,"world"));
  CameraPlan plan=new CameraPlan(200,List.of(new CameraShot("test",CameraDefinition.Beat.ESTABLISH,0,200,cameraPoints)));
  ReplayData out=new HighlightReplayComposer().compose(source,100,300,plan);
  assertEquals(200,out.getDuration()); assertEquals(original,source.getActions().size());
  List<ActionData> zero=out.getActions().get(0); assertEquals(ActionType.SPAWN,zero.get(0).getType());
  assertTrue(zero.stream().anyMatch(a->a.getType()==ActionType.CUSTOM && a.getPacketData() instanceof ChatData c && c.getMessage().startsWith(HighlightReplayComposer.CAMERA_MARKER + ":")));
  assertTrue(out.getActions().get(199).stream().anyMatch(a->HighlightReplayComposer.CAMERA_NAME.equals(a.getName()) && a.getPacketData() instanceof MovingData));
 }
 private static SpawnData spawn() { return new SpawnData(UUID.randomUUID(),new LocationData(0,64,0,"world"),new SignatureData("p","","")); }
}
