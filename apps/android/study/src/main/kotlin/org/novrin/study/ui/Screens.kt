package org.novrin.study.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.novrin.study.contract.Kind
import org.novrin.study.ui.StudyState.Screen

/** The whole app: a header with Back, the current screen, and a snackbar for "This looks wrong" replies. */
@Composable
fun StudyApp(study: StudyState) {
    val st by study.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(st.message) {
        st.message?.let {
            snackbar.showSnackbar(it)
            study.clearMessage()
        }
    }
    val screen = st.screen
    BackHandler(enabled = screen is Screen.Subject || screen is Screen.InTopic) { study.back() }
    Scaffold(
        topBar = { Header(screen, onBack = { study.back() }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (screen) {
                Screen.Loading -> Centered { CircularProgressIndicator() }
                Screen.Unavailable -> UnavailableScreen(onRetry = { study.start() })
                Screen.Blocked -> Centered {
                    Text(StudyState.BLOCKED, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                }
                is Screen.Home -> HomeScreen(screen, onSubject = { study.openSubject(it) })
                is Screen.Subject -> SubjectScreen(screen, onTopic = { study.openTopic(it) })
                is Screen.Notes -> NotesScreen(screen, study)
                is Screen.Practice -> PracticeScreen(screen, study)
                is Screen.Test -> TestScreen(screen, study)
                is Screen.Result -> ResultScreen(screen, study)
            }
        }
    }
}

@Composable
private fun Header(screen: Screen, onBack: () -> Unit) {
    val title = when (screen) {
        is Screen.Subject -> screen.subject.name
        is Screen.InTopic -> screen.topic.title
        else -> "Novrin Study"
    }
    val canGoBack = screen is Screen.Subject || screen is Screen.InTopic
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (canGoBack) TextButton(onClick = onBack) { Text("← Back") }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp).weight(1f),
        )
    }
}

@Composable
private fun Centered(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

@Composable
private fun UnavailableScreen(onRetry: () -> Unit) = Centered {
    Text(UNAVAILABLE, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Text(
        "Novrin Study gets its lessons from Novrin Kids. Try again in a minute.",
        style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
    )
    Button(onClick = onRetry, modifier = Modifier.heightIn(min = 56.dp)) { Text("Try again") }
}

@Composable
private fun HomeScreen(home: Screen.Home, onSubject: (String) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Hello, ${home.firstName}!", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Term 1 subjects", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
        }
        items(home.subjects, key = { it.subject.code }) { line ->
            Card(onClick = { onSubject(line.subject.code) }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(line.subject.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Text("${line.progress.mastered} / ${line.progress.total} learnt", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun SubjectScreen(subject: Screen.Subject, onTopic: (String) -> Unit) {
    if (subject.weeks.isEmpty()) {
        Centered {
            Text("No topics yet. Your parent is still checking them.", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for ((week, topics) in subject.weeks) {
            item(key = "week-$week") {
                Text("Week $week", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            }
            items(topics, key = { it.id }) { topic ->
                Card(onClick = { onTopic(topic.id) }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (topic.mastered) "✓" else "",
                            color = RightColor,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(36.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(topic.title, style = MaterialTheme.typography.titleMedium)
                            topic.bestScore?.let {
                                Text("Best score: $it%", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotesScreen(notes: Screen.Notes, study: StudyState) {
    val lessons = remember(notes.topic.id) { notes.topic.lessons.sortedBy { it.ord } }
    var reporting by rememberSaveable { mutableStateOf(false) }
    if (lessons.isEmpty()) {
        Centered { Button(onClick = { study.startPractice() }) { Text("Start practice") } }
        return
    }
    key(notes.topic.id) {
        val pager = rememberPagerState(pageCount = { lessons.size })
        val scope = rememberCoroutineScope()
        Column(Modifier.fillMaxSize()) {
            HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Text(lessons[page].title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.size(12.dp))
                    MarkdownText(lessons[page].body)
                    TextButton(onClick = { reporting = true }, modifier = Modifier.padding(top = 16.dp)) { Text("This looks wrong") }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                    enabled = pager.currentPage > 0,
                    modifier = Modifier.heightIn(min = 56.dp),
                ) { Text("Back") }
                Text("${pager.currentPage + 1} / ${lessons.size}", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                if (pager.currentPage < lessons.lastIndex) {
                    Button(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, modifier = Modifier.heightIn(min = 56.dp)) { Text("Next") }
                } else {
                    Button(onClick = { study.startPractice() }, modifier = Modifier.heightIn(min = 56.dp)) { Text("Practice") }
                }
            }
        }
    }
    if (reporting) ReportDialog(onDismiss = { reporting = false }, onSend = { study.reportProblem(null, it) })
}

@Composable
private fun PracticeScreen(p: Screen.Practice, study: StudyState) {
    var reporting by rememberSaveable { mutableStateOf(false) }
    val q = p.question
    if (q == null) {
        Centered {
            Text("Practice finished!", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Now try the topic test: ${p.topic.test.size} questions, and you see your score at the end.", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            Button(onClick = { study.startTest() }, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) { Text("Start the topic test") }
            OutlinedButton(onClick = { study.openNotes() }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Read the notes again") }
        }
        return
    }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Practice — question ${p.index + 1} of ${p.topic.practice.size}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        MarkdownText(q.body)
        if (q.kind == Kind.THEORY) {
            OutlinedTextField(
                value = p.theoryText,
                onValueChange = { study.typeTheory(it) },
                label = { Text("Your answer") },
                enabled = !p.revealed,
                minLines = 3,
                textStyle = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!p.revealed) {
                Button(onClick = { study.revealAnswer() }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Show answer") }
            } else {
                FeedbackCard(title = "Model answer — compare it with yours", body = q.answer, explanation = q.explanation, good = null)
            }
        } else {
            q.options.forEachIndexed { i, option ->
                val letter = org.novrin.study.domain.Quiz.letter(i)
                val fb = p.feedback
                val tone = when {
                    fb != null && letter == fb.answer -> true
                    fb != null && letter == p.chosen -> false
                    else -> null
                }
                OptionButton(option, selected = letter == p.chosen, tone = tone, enabled = fb == null && !p.checking) { study.choose(letter) }
            }
            if (p.checking) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            p.feedback?.let { fb ->
                FeedbackCard(
                    title = if (fb.correct) "Correct!" else "Not quite. The answer is ${fb.answer}.",
                    body = null, explanation = fb.explanation, good = fb.correct,
                )
            }
        }
        Button(
            onClick = { study.nextQuestion() },
            enabled = p.answered,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text(if (p.index == p.topic.practice.lastIndex) "Finish practice" else "Next question") }
        TextButton(onClick = { reporting = true }) { Text("This looks wrong") }
    }
    if (reporting) ReportDialog(onDismiss = { reporting = false }, onSend = { study.reportProblem(q.id, it) })
}

/** A big answer button: [tone] true = the right answer, false = a wrong choice, null = not marked. */
@Composable
private fun OptionButton(text: String, selected: Boolean, tone: Boolean?, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container = when (tone) {
        true -> RightColor
        false -> WrongColor
        null -> if (selected) colors.primary else colors.surfaceVariant
    }
    val content = if (tone != null || selected) colors.surface else colors.onSurface
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = container, contentColor = content,
            disabledContainerColor = container, disabledContentColor = content,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun FeedbackCard(title: String, body: String?, explanation: String, good: Boolean?) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = when (good) {
                    true -> RightColor
                    false -> WrongColor
                    null -> MaterialTheme.colorScheme.onPrimaryContainer
                },
            )
            body?.let { MarkdownText(it) }
            MarkdownText(explanation)
        }
    }
}

@Composable
private fun TestScreen(t: Screen.Test, study: StudyState) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            "Topic test — question ${t.index + 1} of ${t.topic.test.size} · ${t.answeredCount} answered",
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            t.topic.test.forEachIndexed { i, q ->
                val done = q.id in t.answers
                val here = i == t.index
                Button(
                    onClick = { study.goToTestQuestion(i) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (here) MaterialTheme.colorScheme.primary else if (done) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (here) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    ),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(48.dp),
                ) { Text("${i + 1}") }
            }
        }
        MarkdownText(t.question.body)
        t.question.options.forEachIndexed { i, option ->
            val letter = org.novrin.study.domain.Quiz.letter(i)
            OptionButton(option, selected = t.answers[t.question.id] == letter, tone = null, enabled = !t.submitting) { study.answerTest(letter) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { study.goToTestQuestion(t.index - 1) }, enabled = t.index > 0, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Previous") }
            OutlinedButton(onClick = { study.goToTestQuestion(t.index + 1) }, enabled = t.index < t.topic.test.lastIndex, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Next") }
        }
        if (t.submitting) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
        } else {
            Button(onClick = { study.submitTest() }, enabled = t.canSubmit, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
                Text(if (t.canSubmit) "Submit test" else "Answer all ${t.topic.test.size} questions to submit")
            }
        }
    }
}

@Composable
private fun ResultScreen(r: Screen.Result, study: StudyState) = Centered {
    Text(
        r.message,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        color = if (r.result.mastered) RightColor else MaterialTheme.colorScheme.onBackground,
    )
    if (!r.result.mastered) {
        Button(onClick = { study.retryPractice() }, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) { Text("Try the practice again") }
    }
    OutlinedButton(onClick = { study.back() }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Back to ${r.subject.name}") }
}

@Composable
private fun ReportDialog(onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("This looks wrong") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Tell your parent what looks wrong.", style = MaterialTheme.typography.bodyLarge)
                OutlinedTextField(value = note, onValueChange = { note = it.take(500) }, minLines = 3, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = { onSend(note); onDismiss() }, enabled = note.isNotBlank()) { Text("Send") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

const val UNAVAILABLE = "Please wait, Novrin is updating"
