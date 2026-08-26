package com.aalter.liveagent

import android.content.Context
import com.aalter.liveagent.data.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * حاوية بسيطة: نفس المخزن تُستخدم من الشاشات ومن الخدمة الأمامية،
 * فلا ينقطع التدفق الحي عندما تنتقل بين التبويبات أو تُقفل الشاشة.
 */
object AppContainer {

    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var repository: Repository? = null

    fun repository(context: Context): Repository {
        val existing = repository
        if (existing != null) return existing
        val created = Repository(context.applicationContext, scope)
        repository = created
        return created
    }
}
