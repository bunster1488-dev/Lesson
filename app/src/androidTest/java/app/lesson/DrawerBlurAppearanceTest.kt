package app.lesson

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.ui.*
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Real AGSL/backdrop composition: sharp high-contrast text-like stripes at the screen edge. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 33)
class DrawerBlurAppearanceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fullyOpenDrawerObscuresFarEdgeAndClosingRestoresIt() {
        val progress = mutableFloatStateOf(0f)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("ru")) {
                LessonTheme(Preferences(theme="amoled", reducedMotion=true)) {
                    val backdrop = rememberDrawerBackdrop(true)
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        Box(Modifier.fillMaxSize().graphicsLayer {
                            translationX=drawerPageShift(size.width,progress.floatValue,false)
                        }.lessonDrawerBackdrop(backdrop)) {
                            Canvas(Modifier.fillMaxSize()) {
                                val stripe=8.dp.toPx()
                                for(i in 0..(size.height/stripe).toInt())drawRect(
                                    if(i%2==0)Color.White else Color.Black,
                                    topLeft=Offset(0f,i*stripe),size=Size(size.width,stripe)
                                )
                                drawRect(Color.White,topLeft=Offset(0f,size.height*.15f),size=Size(size.width,size.height*.1f))
                                drawRect(Color.Black,topLeft=Offset(0f,size.height*.8f),size=Size(size.width,size.height*.1f))
                            }
                        }
                        LessonMenu(
                            options=listOf(LessonMenuOption("Библиотека",Icons.Outlined.MenuBook,open={})),
                            progress={progress.floatValue},backdrop=backdrop,isOpen=progress.floatValue>0f,
                            isDragging=false,onDragStart={},onDrag={},onDragEnd={},onDismiss={},onSelect={}
                        )
                    }
                }
            }
        }
        val closed=farEdgeContrast(compose.onRoot().captureToImage())
        assertTrue("Closed drawer must leave the scene sharp: $closed",closed>.9f)
        compose.runOnIdle{progress.floatValue=.5f}
        val half=compose.onRoot().captureToImage()
        save(half,"drawer-blur-half.png")
        val halfContrast=farEdgeContrast(half)
        assertTrue("Half opening leaves the far edge clearer than the full blur: $halfContrast",
            halfContrast > .1f && halfContrast < closed)
        compose.runOnIdle{progress.floatValue=.75f}
        val mostlyOpen=compose.onRoot().captureToImage()
        save(mostlyOpen,"drawer-blur-mostly-open.png")
        val mostlyBlurred=farEdgeContrast(mostlyOpen)
        compose.runOnIdle{progress.floatValue=1f}
        val full=compose.onRoot().captureToImage()
        val blurred=farEdgeContrast(full)
        save(full,"drawer-blur-full.png")
        println("Drawer far-edge contrast: closed=$closed, half=${farEdgeContrast(half)}, mostly=$mostlyBlurred, full=$blurred")
        // The partially opened panel must already soften the far edge, while its
        // final, stronger blur is checked separately below.
        assertTrue("After the panel passes half of the screen, blur must reach its far edge: $mostlyBlurred",mostlyBlurred<.45f)
        assertTrue("Full opening must blur even x=96–99% of the screen: $blurred",blurred<.1f)
        val fullPixels=full.toPixelMap()
        val broadSignal=fullPixels[(full.width*.97f).toInt(),(full.height*.20f).toInt()].luminance()-
            fullPixels[(full.width*.97f).toInt(),(full.height*.85f).toInt()].luminance()
        assertTrue("Frost must preserve broad backdrop shapes, rather than paint a flat overlay: $broadSignal",broadSignal>.25f)
        compose.runOnIdle{progress.floatValue=0f}
        assertTrue("Closing must remove the blur and restore sharp pixels",farEdgeContrast(compose.onRoot().captureToImage())>.9f)
    }

    private fun farEdgeContrast(image:ImageBitmap):Float {
        val pixels=image.toPixelMap();var darkest=1f;var lightest=0f
        for(x in (pixels.width*.96f).toInt() until (pixels.width*.99f).toInt() step 3)
            for(y in (pixels.height*.4f).toInt() until (pixels.height*.65f).toInt() step 2) {
                val value=pixels[x,y].luminance()
                darkest=minOf(darkest,value);lightest=maxOf(lightest,value)
            }
        // Normalise out the graphite tint: darkening sharp stripes alone must not pass.
        return (lightest-darkest)/(lightest+darkest).coerceAtLeast(.001f)
    }
    private fun save(image:ImageBitmap,name:String) {
        val output=File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null),name)
        output.outputStream().use{image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
    }
}
