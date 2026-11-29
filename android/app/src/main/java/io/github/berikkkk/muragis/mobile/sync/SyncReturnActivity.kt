package io.github.berikkkk.muragis.mobile.sync

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import io.github.berikkkk.muragis.mobile.ui.MainActivity

/** Браузерде кіру аяқталғанда «Mura GIS» батырмасы (muragis://sync) — ашық тұрған негізгі терезені алдыға шығарады да, өзі жабылады. */
class SyncReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
