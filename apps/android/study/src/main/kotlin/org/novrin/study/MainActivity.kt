package org.novrin.study

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import org.novrin.study.ui.StudyApp
import org.novrin.study.ui.StudyTheme
import org.novrin.study.ui.StudyViewModel

/** Novrin Study (docs/specs/STUDY_APP.md): lessons, practice and topic tests served by Novrin Kids. */
class MainActivity : ComponentActivity() {
    private val vm: StudyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { StudyTheme { StudyApp(vm.study) } }
    }

    override fun onResume() {
        super.onResume()
        vm.study.retryIfUnavailable()
    }
}
