package org.denialdroid.app
import org.junit.Test
import org.junit.Assert.*
import java.nio.file.Files
class AptSourcesTest {
    private val official="""
Types: deb
URIs: http://deb.debian.org/debian
Suites: trixie trixie-updates
Components: main
Signed-By: /usr/share/keyrings/debian-archive-keyring.pgp

Types: deb
URIs: http://deb.debian.org/debian-security
Suites: trixie-security
Components: main
Signed-By: /usr/share/keyrings/debian-archive-keyring.pgp
    """.trimIndent()+"\n"
    @Test fun switchOnlyOfficialUrisAndPreserveSignatures(){
        val first=AptSources.replaceOfficialUris(official,AptSources.primary)
        assertTrue(first.contains("URIs: https://deb.debian.org/debian\n"))
        val second=AptSources.replaceOfficialUris(first,AptSources.alternate)
        assertTrue(second.contains("URIs: https://ftp.debian.org/debian\n"))
        assertTrue(second.contains("URIs: https://security.debian.org/debian-security\n"))
        assertEquals(2, second.lines().count{it=="Signed-By: /usr/share/keyrings/debian-archive-keyring.pgp"})
        assertFalse(second.contains("trusted=yes"))
    }
    @Test fun customSourceIsNotOverwritten(){
        try{AptSources.replaceOfficialUris(official.replace("http://deb.debian.org/debian\n","https://example.invalid/debian\n"),AptSources.primary);fail("custom source changed")}
        catch(_:IllegalArgumentException){}
    }
    @Test fun writeSafePolicyWithoutDisablingExpiration(){
        val r=Files.createTempDirectory("denial-apt")
        try{
            val sources=Files.createDirectories(r.resolve("etc/apt/sources.list.d"));val conf=Files.createDirectories(r.resolve("etc/apt/apt.conf.d"))
            Files.write(sources.resolve("debian.sources"),official.toByteArray())
            AptSources.configure(r,AptSources.primary,"-----BEGIN CERTIFICATE-----\n"+"A".repeat(5000)+"\n-----END CERTIFICATE-----")
            val policy=String(Files.readAllBytes(conf.resolve("99denialdroid-https")))
            assertTrue(policy.contains("Acquire::Check-Valid-Until \"true\""))
            assertTrue(policy.contains("Acquire::https::Verify-Peer \"true\""))
            assertFalse(policy.contains("false"))
            assertEquals(official,String(Files.readAllBytes(r.resolve("etc/apt/denialdroid-debian.sources.original"))))
        }finally{RootfsArchive.deleteTree(r)}
    }
}
