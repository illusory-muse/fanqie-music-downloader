package io.github.becomeillusory.fanqiemusic

import io.github.becomeillusory.fanqiemusic.core.M4aTagger
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 对样本 m4a 副本嵌入标签。样本不在仓库里（本地验证时通过环境变量
 * FANQIE_SAMPLE_M4A / FANQIE_SAMPLE_COVER 指向），CI 上自动跳过。
 * 嵌入结果写到 FANQIE_TAGGED_OUT，供 ffprobe 对拍。
 */
class M4aTaggerTest {
    @Test fun embedIntoSampleCopy() {
        val samplePath = System.getenv("FANQIE_SAMPLE_M4A")
        assumeTrue("no sample configured", !samplePath.isNullOrBlank())
        val sample = File(samplePath!!)
        assumeTrue(sample.exists())
        val cover = System.getenv("FANQIE_SAMPLE_COVER")?.let { File(it) }
            ?.takeIf { it.exists() }?.readBytes()
        val out = File(System.getenv("FANQIE_TAGGED_OUT") ?: "tagged-sample.m4a")
        out.parentFile?.mkdirs()
        M4aTagger.embed(sample, out, "测试歌曲", "测试歌手", "测试专辑", cover)
        assertTrue(out.length() > 0)
        // 顶层 box 结构完整
        val bytes = out.readBytes()
        assertTrue(String(bytes, 4, 4, Charsets.ISO_8859_1) == "ftyp")
    }

    @Test fun rejectsNonM4a() {
        try {
            M4aTagger.embedBytes("not an mp4 file at all".toByteArray(), "t", "a", "al", null)
            throw AssertionError("should throw")
        } catch (e: M4aTagger.TagException) {
            assertTrue(e.message!!.isNotBlank())
        }
    }
}
