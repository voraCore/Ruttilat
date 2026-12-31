package com.ruttilat.studio.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import com.ruttilat.studio.data.BackgroundSettings
import com.ruttilat.studio.data.StudioProject

/** One physical-coordinate crop/transform contract for native preview and exported backgrounds. */
object BackgroundGeometry {
    /** How many points of the film one point of the picture fills where it is seen closest: after its cut, its own size and the slow movement towards it. */
    internal fun sharpness(project:StudioProject,wide:Int,tall:Int,width:Int,height:Int):Float {
        val b=project.backgroundSettings
        val cutWide=wide*(b.cropRight-b.cropLeft);val cutTall=tall*(b.cropBottom-b.cropTop)
        val rw=if(b.rotationDegrees%180!=0)cutTall else cutWide
        val rh=if(b.rotationDegrees%180!=0)cutWide else cutTall
        val fit=if(b.fit=="contain")minOf(width/rw,height/rh)else maxOf(width/rw,height/rh)
        return fit*b.scale*(if(b.moving)Backdrop.closest(b) else 1f)
    }
    fun drawImage(canvas:Canvas, bitmap:Bitmap, b:BackgroundSettings, width:Int,height:Int) {
        if(b.soft>0f) {
            val blurred=SoftPicture.of(bitmap,b.soft)
            drawImage(canvas,blurred,b.copy(soft=0f),width,height)
            return
        }
        val source=RectF(bitmap.width*b.cropLeft,bitmap.height*b.cropTop,bitmap.width*b.cropRight,bitmap.height*b.cropBottom)
        val rotated=b.rotationDegrees%180!=0
        val rw=if(rotated)source.height() else source.width()
        val rh=if(rotated)source.width() else source.height()
        val fit=if(b.fit=="contain")minOf(width/rw,height/rh)else maxOf(width/rw,height/rh)
        val dw=source.width()*fit;val dh=source.height()*fit
        canvas.save()
        canvas.clipRect(0,0,width,height)
        canvas.translate(width*(.5f+b.offsetX),height*(.5f+b.offsetY))
        canvas.scale(b.scale*(if(b.mirrorX)-1f else 1f),b.scale)
        canvas.rotate(b.rotationDegrees.toFloat())
        val matrix=Matrix().apply { setRectToRect(source,RectF(-dw/2,-dh/2,dw/2,dh/2),Matrix.ScaleToFit.FILL) }
        // Clamp the drawn source to the chosen rectangle, including when zoomed out.
        canvas.clipRect(-dw/2,-dh/2,dw/2,dh/2)
        canvas.drawBitmap(bitmap,matrix,Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { colorFilter=SceneGrade.filter(b) })
        canvas.restore()
    }
    @OptIn(UnstableApi::class)
    fun videoEffects(project:StudioProject):List<Effect> {
        val b=project.backgroundSettings
        val (w,h)=SceneRenderer.dimensions(project)
        return buildList {
            add(Crop(2*b.cropLeft-1,2*b.cropRight-1,1-2*b.cropBottom,1-2*b.cropTop))
            if(b.rotationDegrees!=0)add(ScaleAndRotateTransformation.Builder().setRotationDegrees(-b.rotationDegrees.toFloat()).build())
            if(b.mirrorX)add(ScaleAndRotateTransformation.Builder().setScale(-1f,1f).build())
            add(Presentation.createForWidthAndHeight(w,h,if(b.fit=="contain")Presentation.LAYOUT_SCALE_TO_FIT else Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
            if(b.scale!=1f||b.offsetX!=0f||b.offsetY!=0f)add(MatrixTransformation {
                Matrix().apply { setScale(b.scale,b.scale);postTranslate(2*b.offsetX,-2*b.offsetY) }
            })
            SceneGrade.film(b)?.let(::add)
            if(b.soft>0f)add(SoftFilm(b.soft))
        }
    }
}
