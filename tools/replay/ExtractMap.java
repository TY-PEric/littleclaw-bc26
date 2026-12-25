import battlecode.schema.*;
import battlecode.world.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.zip.GZIPInputStream;
/** Extract the maps embedded in a .bc26 replay header into .map26 files (review tool). */
public class ExtractMap {
    public static void main(String[] args) throws Exception {
        File outDir = new File(args[0]);
        for (int a = 1; a < args.length; a++) {
            byte[] raw;
            try (InputStream in = new GZIPInputStream(new FileInputStream(args[a]))) { raw = in.readAllBytes(); }
            GameWrapper gw = GameWrapper.getRootAsGameWrapper(ByteBuffer.wrap(raw));
            for (int e = 0; e < gw.eventsLength(); e++) {
                EventWrapper ew = gw.events(e);
                if (ew.eType() != Event.MatchHeader) continue;
                MatchHeader mh = (MatchHeader) ew.e(new MatchHeader());
                LiveMap m = GameMapIO.Serial.deserialize(mh.map(), false);
                File f = new File(outDir, m.getMapName() + ".map26");
                if (!f.exists()) { GameMapIO.writeMap(m, outDir); System.out.println("wrote " + f.getName() + " " + m.getWidth() + "x" + m.getHeight()); }
            }
        }
    }
}
