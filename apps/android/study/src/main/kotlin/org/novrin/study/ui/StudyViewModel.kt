package org.novrin.study.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import org.novrin.study.BuildConfig
import org.novrin.study.data.FakeStudyClient
import org.novrin.study.data.KidsClient

/** Holds [StudyState] across rotation, talking to Novrin Kids (or the sample content in a sample debug build). */
class StudyViewModel(app: Application) : AndroidViewModel(app) {
    private val kids = if (BuildConfig.SAMPLE_CONTENT) null else KidsClient(app)
    val study = StudyState(kids ?: FakeStudyClient(), viewModelScope)

    init {
        study.start()
    }

    override fun onCleared() {
        kids?.close()
    }
}
