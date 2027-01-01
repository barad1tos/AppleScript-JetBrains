package com.intellij.plugin.applescript.test.service

import com.intellij.openapi.util.SystemInfo
import com.intellij.plugin.applescript.lang.dictionary.icons.DictionaryIconFileLoader
import com.intellij.plugin.applescript.lang.dictionary.icons.DictionaryIconLoader
import com.intellij.plugin.applescript.lang.dictionary.icons.highestResolutionIcon
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.swing.Icon

class DictionaryIconLoaderTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `icon selection uses the largest square resolution and preserves source priority on ties`() {
        val large = BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB)
        val small = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
        val wide = BufferedImage(512, 128, BufferedImage.TYPE_INT_ARGB)
        val sameSize = BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB)

        assertSame(large, listOf(large, small, wide).highestResolutionIcon())
        assertSame(large, listOf(small, large, sameSize).highestResolutionIcon())
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(
        strings = [
            "<invalid/>",
            "<plist><dict><key>CFBundleIconName</key><string> </string></dict></plist>",
            "<plist><dict><key>CFBundleIconFile</key><string> </string></dict></plist>",
        ],
    )
    fun `loadFromBundle uses the application name when icon metadata is unavailable`(plist: String?) {
        val applicationBundle = tempDir.resolve("Sample.app")
        val contents = applicationBundle.resolve("Contents")
        val resources = Files.createDirectories(contents.resolve("Resources"))
        plist?.let { contents.resolve("Info.plist").toFile().writeText(it) }
        resources.resolve("Sample.png").writeSolidIcon(Color.GREEN)
        resources.resolve("AppIcon.png").writeSolidIcon(Color.RED)

        assertSolidIcon(Color.GREEN, applicationBundle.loadSampleIcon())
    }

    @Test
    fun `loadFromBundle finds a named file without an icon file key`() {
        val applicationBundle = tempDir.resolve("Sample.app")
        val contents = applicationBundle.resolve("Contents")
        val resources = Files.createDirectories(contents.resolve("Resources"))
        contents
            .resolve("Info.plist")
            .toFile()
            .writeText("<plist><dict><key>CFBundleIconName</key><string>Brand</string></dict></plist>")
        resources.resolve("Brand.tif").writeSolidIcon(Color.GREEN)
        resources.resolve("Sample.png").writeSolidIcon(Color.RED)

        assertSolidIcon(Color.GREEN, applicationBundle.loadSampleIcon())
    }

    @Test
    fun `an unrecognized TIFF does not displace a valid alternative`() {
        val applicationBundle = tempDir.resolve("Sample.app")
        val resources = Files.createDirectories(applicationBundle.resolve("Contents/Resources"))
        resources.resolve("Sample.tiff").toFile().writeText("Not an image")
        resources.resolve("Sample.tif").writeSolidIcon(Color.GREEN)

        assertSolidIcon(Color.GREEN, applicationBundle.loadSampleIcon())
    }

    @Test
    fun `candidate lookup rejects a valid image with an unsupported extension`() {
        val file = tempDir.resolve("Sample.txt").toFile()
        file.writeBytes(pngBytes(Color.GREEN, 32))

        assertNull(DictionaryIconFileLoader.loadCandidateIcon(file, "Sample"))
    }

    @Test
    fun `loadFromBundle falls back to system icon when icns resource is missing`() {
        val applicationBundle = tempDir.resolve("AssetCatalogOnly.app")
        val contents = applicationBundle.resolve("Contents")
        Files.createDirectories(contents.resolve("Resources"))
        contents
            .resolve("Info.plist")
            .toFile()
            .writeText(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <plist version="1.0"><dict><key>CFBundleIconFile</key><string>AppIcon</string></dict></plist>
                """.trimIndent(),
            )

        assertNotNull(DictionaryIconLoader.loadFromBundle(applicationBundle.toFile(), "AssetCatalogOnly"))
    }

    @Test
    fun `loadFromBundle prefers a named bundle image to the system icon`() {
        assumeTrue(SystemInfo.isMac)
        val applicationBundle = createLocalizedIconBundle(Color.RED)

        assertSolidIcon(Color.RED, applicationBundle.loadSampleIcon())
    }

    @Test
    fun `loadFromBundle prefers the named image to a competing recursive icon`() {
        assumeTrue(SystemInfo.isMac)
        val applicationBundle = createLocalizedIconBundle(Color.GREEN)
        applicationBundle.resolve("Contents/Resources/Sample.png").writeSolidIcon(Color.BLUE)

        assertSolidIcon(Color.GREEN, applicationBundle.loadSampleIcon())
    }

    @Test
    fun `loadFromBundle prefers a higher resolution named image over a smaller icon file`() {
        assumeTrue(SystemInfo.isMac)
        val applicationBundle = createLocalizedIconBundle(Color.GREEN, iconFile = "Legacy")
        applicationBundle.resolve("Contents/Resources/Legacy.png").writeSolidIcon(Color.BLUE, size = 32)

        assertSolidIcon(Color.GREEN, applicationBundle.loadSampleIcon())
    }

    @Test
    fun `loadFromBundle keeps a sharper icon file when the named image is smaller`() {
        val applicationBundle = createLocalizedIconBundle(Color.GREEN, iconFile = "Legacy")
        applicationBundle.resolve("Contents/Resources/Legacy.png").writeSolidIcon(Color.BLUE, size = 128)

        assertSolidIcon(Color.BLUE, applicationBundle.loadSampleIcon())
    }

    @Test
    fun `loadFromBundle compares file variants when the icon name has no extension`() {
        val applicationBundle = createLocalizedIconBundle(Color.GREEN, iconFile = "Legacy")
        val resources = applicationBundle.resolve("Contents/Resources")
        resources.resolve("Legacy.png").writeSolidIcon(Color.BLUE, size = 32)
        resources.resolve("Legacy.tiff").writeSolidIcon(Color.RED, size = 128)

        assertSolidIcon(Color.RED, applicationBundle.loadSampleIcon())
    }

    @Test
    fun `loadFromBundle considers a larger localized file alongside the named image`() {
        assumeTrue(SystemInfo.isMac)
        val applicationBundle = createLocalizedIconBundle(Color.GREEN, iconFile = "Legacy")
        applicationBundle.resolve("Contents/Resources/en.lproj/Legacy.png").writeSolidIcon(Color.BLUE, size = 128)

        assertSolidIcon(Color.BLUE, applicationBundle.loadSampleIcon())
    }

    @Test
    fun `loadFromBundle compares TIFF frames before choosing the source`() {
        val applicationBundle = createLocalizedIconBundle(Color.GREEN, iconFile = "Legacy")
        val file = applicationBundle.resolve("Contents/Resources/Legacy.tiff").toFile()
        val writer = ImageIO.getImageWritersByFormatName("TIFF").next()
        ImageIO.createImageOutputStream(file).use { output ->
            try {
                writer.output = output
                writer.prepareWriteSequence(null)
                writer.writeToSequence(IIOImage(solidImage(Color.BLUE, 32), null, null), null)
                writer.writeToSequence(IIOImage(solidImage(Color.RED, 128), null, null), null)
                writer.endWriteSequence()
            } finally {
                writer.dispose()
            }
        }

        assertSolidIcon(Color.RED, applicationBundle.loadSampleIcon())
    }

    @Test
    fun `loadFromBundle uses the largest ICNS frame even when a smaller frame comes last`() {
        val applicationBundle = tempDir.resolve("Sample.app")
        val resources = Files.createDirectories(applicationBundle.resolve("Contents/Resources"))
        applicationBundle
            .resolve("Contents/Info.plist")
            .toFile()
            .writeText(
                """<plist version="1.0"><dict><key>CFBundleIconFile</key><string>AppIcon</string></dict></plist>""",
            )
        val frames = listOf("ic13" to pngBytes(Color.RED, 256), "ic11" to pngBytes(Color.BLUE, 32))
        // Both the container and each frame include a four-byte type and a four-byte length.
        val headerSize = 8
        DataOutputStream(Files.newOutputStream(resources.resolve("AppIcon.icns"))).use { output ->
            output.writeBytes("icns")
            output.writeInt(headerSize + frames.sumOf { headerSize + it.second.size })
            for ((type, bytes) in frames) {
                output.writeBytes(type)
                output.writeInt(headerSize + bytes.size)
                output.write(bytes)
            }
        }

        assertSolidIcon(Color.RED, applicationBundle.loadSampleIcon())
    }

    @Test
    fun `loadFromBundle recursively uses app resource icon before nested extension icon`() {
        val applicationBundle = tempDir.resolve("RecursiveIcon.app")
        val appResources = applicationBundle.resolve("Contents/Resources")
        val extensionResources =
            applicationBundle.resolve("Contents/PlugIns/RecursiveShareExtension.appex/Contents/Resources")
        Files.createDirectories(appResources)
        Files.createDirectories(extensionResources)
        appResources.resolve("AppIcon.png").writeSolidIcon(Color.RED)
        extensionResources.resolve("icon.png").writeSolidIcon(Color.BLUE)
        applicationBundle
            .resolve("Contents/Info.plist")
            .toFile()
            .writeText(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <plist version="1.0"><dict><key>CFBundleIconFile</key><string>MissingIcon</string></dict></plist>
                """.trimIndent(),
            )

        val loadedIcon =
            requireNotNull(DictionaryIconLoader.loadFromBundle(applicationBundle.toFile(), "RecursiveIcon"))

        assertSolidIcon(Color.RED, loadedIcon)
    }

    private fun createLocalizedIconBundle(
        iconColor: Color,
        iconFile: String = "AppIcon",
    ): Path {
        val applicationBundle = tempDir.resolve("Sample.app")
        val contents = applicationBundle.resolve("Contents")
        // NSBundle resolves localized images, but the direct and recursive file searches skip them.
        val localizedResources = Files.createDirectories(contents.resolve("Resources/en.lproj"))
        localizedResources.resolve("AppIcon.png").writeSolidIcon(iconColor)
        contents
            .resolve("Info.plist")
            .toFile()
            .writeText(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <plist version="1.0"><dict>
                    <key>CFBundlePackageType</key><string>APPL</string>
                    <key>CFBundleDevelopmentRegion</key><string>en</string>
                    <key>CFBundleIconFile</key><string>$iconFile</string>
                    <key>CFBundleIconName</key><string>AppIcon</string>
                </dict></plist>
                """.trimIndent(),
            )
        return applicationBundle
    }
}

private fun Path.loadSampleIcon(): Icon = requireNotNull(DictionaryIconLoader.loadFromBundle(toFile(), "Sample"))

private fun assertSolidIcon(
    expectedColor: Color,
    icon: Icon,
) {
    val image = icon.renderIcon()
    for (x in 0 until image.width) {
        for (y in 0 until image.height) {
            assertEquals(expectedColor.rgb, image.getRGB(x, y), "Unexpected color at ($x, $y)")
        }
    }
}

private fun Icon.renderIcon(): BufferedImage {
    val image =
        BufferedImage(
            iconWidth.coerceAtLeast(1),
            iconHeight.coerceAtLeast(1),
            BufferedImage.TYPE_INT_ARGB,
        )
    val graphics = image.createGraphics()
    paintIcon(null, graphics, 0, 0)
    graphics.dispose()
    return image
}

private fun Path.writeSolidIcon(
    color: Color,
    size: Int = 64,
) {
    check(ImageIO.write(solidImage(color, size), toFile().extension, toFile()))
}

private fun pngBytes(
    color: Color,
    size: Int,
): ByteArray {
    val output = ByteArrayOutputStream()
    check(ImageIO.write(solidImage(color, size), "png", output))
    return output.toByteArray()
}

private fun solidImage(
    color: Color,
    size: Int,
): BufferedImage {
    val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val graphics = image.createGraphics()
    graphics.color = color
    graphics.fillRect(0, 0, image.width, image.height)
    graphics.dispose()
    return image
}
