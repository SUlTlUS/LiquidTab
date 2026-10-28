import brut.androlib.smali.SmaliBuilder;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.writer.builder.DexBuilder;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import java.nio.file.*;
import java.util.stream.*;

public class AssembleDex {
    public static void main(String[] args) throws Exception {
        DexBuilder dex = new DexBuilder(new Opcodes(21));
        SmaliBuilder smali = new SmaliBuilder(21);
        try (Stream<Path> files = Files.walk(Paths.get(args[0]))) {
            for (Path path : (Iterable<Path>)files.filter(p -> p.toString().endsWith(".smali"))::iterator) {
                if (!smali.buildFile(path.toFile(), dex)) throw new IllegalStateException("Cannot assemble " + path);
            }
        }
        FileDataStore output = new FileDataStore(Paths.get(args[1]).toFile());
        try { dex.writeTo(output); } finally { output.raf.close(); }
        System.out.println("Assembled " + args[1]);
    }
}
