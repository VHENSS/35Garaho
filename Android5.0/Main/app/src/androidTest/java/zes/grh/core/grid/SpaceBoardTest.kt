package zes.grh.core.grid

import android.content.Intent
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import zes.grh.ui.launcher.Home

@RunWith(AndroidJUnit4::class)
class SpaceBoardTest {
    @Test fun twoAxesHomeAndRegularMode() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val home = runner.startActivitySync(Intent(runner.targetContext,Home::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as Home
        runner.waitForIdleSync()
        runner.runOnMainSync {
            val p = home.p
            val before = p.all
            val board = home.board
            val keys = listOf("board.infinite","paged","board.customHome","board.homeX","board.homeY",
                "motion.allOff","cols","rows","tiles","tilesAll")
            fun drag(f:Float) {
                val t = SystemClock.uptimeMillis()
                for (i in 0..2) {
                    val k = if(i==0) .5f else .5f+f
                    val action = if(i==0) MotionEvent.ACTION_DOWN else if(i==1) MotionEvent.ACTION_MOVE else MotionEvent.ACTION_UP
                    val event = MotionEvent.obtain(t,t+100L*i,action,board.width*k,board.height*k,0)
                    try { board.dispatchTouchEvent(event) } finally { event.recycle() }
                }
            }
            try {
                p.edit().putBoolean("board.infinite",true).putBoolean("paged",false)
                    .putBoolean("board.customHome",false).putBoolean("motion.allOff",true)
                    .putInt("cols",12).putInt("rows",8).apply()
                home.model.load(home.model.installed.values.toList())
                home.refresh()
                board.first(false)
                assertTrue(board.spaceHomeBounds(RectF()))
                drag(-.3f)
                assertTrue(board.position>0 && board.positionY>0)
                board.first(false)
                assertEquals(0,board.positionY)
                board.choosingHome=true
                assertTrue(board.setSpaceHome())
                board.choosingHome=false
                drag(.25f)
                assertTrue(board.position<0 && board.positionY<0)
                board.first(false)
                p.edit().putBoolean("paged",true).apply()
                home.refresh()
                drag(-.35f)
                assertTrue(p.getBoolean("board.customHome",false))
                board.first(false)
                assertEquals(0,board.position)
                assertEquals(0,board.positionY)
                board.resetSpaceHome()
                p.edit().putBoolean("board.infinite",false).apply()
                home.refresh()
                drag(-.3f)
                assertEquals(0,board.positionY)
            } finally {
                board.choosingHome=false
                val e=p.edit()
                for(key in keys) when(val v=before[key]) {
                    is Int -> e.putInt(key,v)
                    is Boolean -> e.putBoolean(key,v)
                    is String -> e.putString(key,v)
                    null -> e.remove(key)
                }
                e.apply()
                home.finish()
            }
        }
    }
}
