package com.smith.fcauto.perception

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock

data class PlayerView(val det: Det, val team: Int, val conf: Float = 0f)   // 0 propio · 1 rival · -1 dudoso

data class MatchState(
    val tMs: Long,
    val w: Int,
    val h: Int,
    val ball: BallFix?,
    val players: List<PlayerView>,
    val field: FieldPt?
)

class Perception(ctx: Context) {

    private val app = ctx.applicationContext
    private val detector = Detector(app)
    private val tracker = BallTracker()
    private val spotter = BallSpotter()
    private val teams = TeamClassifier(app)
    private val mapper = PitchMapper(app)

    fun calibrateTeams(frame: Bitmap, own: Det, opp: Det) = teams.calibrate(frame, own, opp)
    fun calibratePitch(screen: List<Pt>, world: List<FieldPt>) = mapper.calibrate(screen, world)

    fun process(frame: Bitmap, tMs: Long = SystemClock.uptimeMillis()): MatchState {
        val dets = detector.detect(frame)
        val ball = tracker.update(dets, frame.width, frame.height, tMs) { hint ->
            spotter.find(frame, hint)
        }
        val players = dets
            .filter { it.cls == ObjClass.PLAYER }
            .map {
                val guess = teams.classify(frame, it)
                PlayerView(it, guess.team, guess.conf)
            }
        val field = ball?.takeIf { mapper.ready }?.let { mapper.map(it.x, it.y) }
        return MatchState(tMs, frame.width, frame.height, ball, players, field)
    }
}
