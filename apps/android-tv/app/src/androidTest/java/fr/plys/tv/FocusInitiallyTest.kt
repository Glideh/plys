package fr.plys.tv

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import fr.plys.tv.ui.PlysButton
import fr.plys.tv.ui.PlysTheme
import fr.plys.tv.ui.focusInitially
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class FocusInitiallyTest {
    @get:Rule val rule = createComposeRule()

    @Test fun rowScrolledBackIntoViewDoesNotTakeTheFocusAgain() {
        rule.setContent {
            PlysTheme {
                LazyColumn(Modifier.size(width = 400.dp, height = 300.dp)) {
                    items(6) { index ->
                        PlysButton({}, Modifier.height(200.dp).testTag("row-$index").focusInitially(index == 0)) {
                            androidx.tv.material3.Text("Row $index")
                        }
                    }
                }
            }
        }
        rule.onNodeWithTag("row-0").assertIsFocused()
        repeat(5) { rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) } }
        rule.onNodeWithTag("row-5").assertIsFocused()
        for (index in 4 downTo 0) {
            rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
            rule.onNodeWithTag("row-$index").assertIsFocused()
        }
    }
}
