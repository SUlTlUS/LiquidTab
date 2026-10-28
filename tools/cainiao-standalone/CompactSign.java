import com.android.apksig.apk.ApkUtils;
import com.android.apksig.internal.apk.ApkSigningBlockUtils;
import com.android.apksig.internal.apk.v2.V2SchemeSigner;
import com.android.apksig.util.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;

/** Uses the Android SDK's signer, preserving the original shared ZIP payload. */
public class CompactSign {
    public static void main(String[] args) throws Exception {
        KeyStore store = KeyStore.getInstance(new File(args[2]), "android".toCharArray());
        ApkSigningBlockUtils.SignerConfig signer = new ApkSigningBlockUtils.SignerConfig();
        signer.privateKey = (PrivateKey)store.getKey("cainiao-bottom-glass", "android".toCharArray());
        signer.keyConfig = new com.android.apksig.KeyConfig.Jca(signer.privateKey);
        signer.certificates = Collections.singletonList((X509Certificate)store.getCertificate("cainiao-bottom-glass"));
        signer.signatureAlgorithms = V2SchemeSigner.getSuggestedSignatureAlgorithms(signer.certificates.get(0).getPublicKey(), 21, false, false);
        try (RandomAccessFile input = new RandomAccessFile(args[0], "r")) {
            DataSource all = DataSources.asDataSource(input);
            var zip = ApkUtils.findZipSections(all);
            long start = zip.getZipCentralDirectoryOffset();
            long eocdOffset = zip.getZipEndOfCentralDirectoryOffset();
            DataSource before = all.slice(0, start);
            DataSource directory = all.slice(start, eocdOffset - start);
            ByteBuffer eocd = zip.getZipEndOfCentralDirectory().duplicate().order(ByteOrder.LITTLE_ENDIAN);
            var result = V2SchemeSigner.generateApkSignatureSchemeV2Block(RunnablesExecutor.SINGLE_THREADED,
                before, directory, DataSources.asDataSource(eocd), Collections.singletonList(signer), false);
            byte[] block = ApkSigningBlockUtils.generateApkSigningBlock(Collections.singletonList(result.signingSchemeBlock));
            byte[] bytes = Files.readAllBytes(Paths.get(args[0]));
            ApkUtils.setZipEocdCentralDirectoryOffset(eocd, start + block.length);
            byte[] ending = new byte[eocd.remaining()]; eocd.get(ending);
            try (OutputStream output = Files.newOutputStream(Paths.get(args[1]))) {
                output.write(bytes, 0, (int)start);
                output.write(block);
                output.write(bytes, (int)start, (int)(eocdOffset-start));
                output.write(ending);
            }
            System.out.println("Compact APK signed: " + Files.size(Paths.get(args[1])) + " bytes");
        }
    }
}
