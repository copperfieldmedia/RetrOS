package org.retros.console.theme

import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/** Controller focus selects the field; activating it opens an app-owned editor. */
@Composable fun ConsoleTextField(
    value: String,onValueChange: (String)->Unit,modifier: Modifier=Modifier,
    enabled: Boolean=true,label: (@Composable ()->Unit)?=null,singleLine: Boolean=false,
    isError: Boolean=false,keyboardOptions: KeyboardOptions=KeyboardOptions.Default,
    visualTransformation: VisualTransformation=VisualTransformation.None,
    leadingIcon: (@Composable ()->Unit)?=null
) {
    var editing by remember {mutableStateOf(false)}
    val interaction=remember {MutableInteractionSource()}
    val focused by interaction.collectIsFocusedAsState()
    val requester=remember {FocusRequester()}
    val window=androidx.compose.ui.platform.LocalWindowInfo.current
    var restoreFocus by remember {mutableStateOf(false)}
    LaunchedEffect(editing,window.isWindowFocused) {
        if(!editing && restoreFocus && window.isWindowFocused) {
            repeat(3){withFrameNanos {}}
            runCatching {requester.requestFocus()};restoreFocus=false
        }
    }
    var selection by remember(value) {mutableStateOf(androidx.compose.ui.text.TextRange(value.length))}
    val shown=visualTransformation.filter(AnnotatedString(value)).text
    val shape=RoundedCornerShape(8.dp)
    Column(modifier.heightIn(min=56.dp).background(LocalTokens.current.panel,shape)
        .border(1.dp,if(isError)LocalTokens.current.error else LocalTokens.current.border,shape)
        .consoleFocusOutline(focused,shape).focusRequester(requester)
        .clickable(interactionSource=interaction,indication=null,enabled=enabled){editing=true}
        .semantics(mergeDescendants=true) {
            editableText=shown
            textSelectionRange=selection
            if(visualTransformation is PasswordVisualTransformation)password()
            // Preserve Android accessibility text entry, without invoking the system IME on focus.
            if(enabled) {
                setText {onValueChange(if(singleLine)it.text.replace('\n',' ').replace('\r',' ').take(4096) else it.text.take(4096));true}
                setSelection {start,end,_->if(start in 0..value.length && end in 0..value.length){selection=androidx.compose.ui.text.TextRange(start,end);true}else false}
                insertTextAtCursor {text->val result=value.replaceRange(selection.min,selection.max,text.text);onValueChange((if(singleLine)result.replace('\n',' ').replace('\r',' ') else result).take(4096));true}
            }
        }.padding(horizontal=14.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if(label!=null)CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.labelSmall,LocalContentColor provides LocalTokens.current.muted){label()}
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            leadingIcon?.invoke()
            Text(shown.ifEmpty {AnnotatedString(" ")},maxLines=if(singleLine)1 else 5,color=if(enabled)LocalTokens.current.text else LocalTokens.current.muted,style=MaterialTheme.typography.bodyLarge)
        }
    }
    if(editing) ConsoleKeyboard(value,visualTransformation,keyboardOptions.keyboardType,label,
        onDone={onValueChange(if(singleLine)it.replace('\n',' ').replace('\r',' ') else it);restoreFocus=true;editing=false},
        onDismiss={restoreFocus=true;editing=false})
}

internal data class ConsoleEdit(val text: String,val cursor: Int=text.length) {
    fun insert(value: String): ConsoleEdit {
        val filtered=value.filter {it=='\n' || !it.isISOControl()}
        var length=minOf(filtered.length,(4096-text.length).coerceAtLeast(0))
        if(length>0 && length<filtered.length && filtered[length-1].isHighSurrogate() && filtered[length].isLowSurrogate())length--
        val accepted=filtered.take(length)
        return ConsoleEdit(text.substring(0,cursor)+accepted+text.substring(cursor),cursor+accepted.length)
    }
    fun backspace(): ConsoleEdit {
        if(cursor==0)return this
        val previous=text.offsetByCodePoints(cursor,-1)
        return ConsoleEdit(text.removeRange(previous,cursor),previous)
    }
    fun move(direction: Int)=copy(cursor=when {direction<0 && cursor>0->text.offsetByCodePoints(cursor,-1);direction>0 && cursor<text.length->text.offsetByCodePoints(cursor,1);else->cursor})
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun ConsoleKeyboard(initial: String,transformation: VisualTransformation,type: KeyboardType,
    label: (@Composable ()->Unit)?,onDone: (String)->Unit,onDismiss: ()->Unit) {
    // Credentials are deliberately neither saved-state nor clipboard-persisted here.
    var edit by remember {mutableStateOf(ConsoleEdit(initial))}
    var upper by remember {mutableStateOf(false)}
    var symbols by remember {mutableStateOf(type in setOf(KeyboardType.Number,KeyboardType.Decimal,KeyboardType.Phone))}
    val clipboard=LocalClipboardManager.current
    val rows=if(symbols)listOf("1234567890","!@#\u0024%&*()","-_=+[]{}",".,:;/?\\'") else listOf("1234567890","qwertyuiop","asdfghjkl","zxcvbnm")
    ConsoleOverlay(onDismiss,null) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(8.dp),contentAlignment=Alignment.Center) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) {
        Surface(Modifier.widthIn(max=660.dp).fillMaxWidth().heightIn(max=maxHeight).semantics {paneTitle="RetrOS keyboard"},shape=RoundedCornerShape(18.dp),color=LocalTokens.current.panel) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(10.dp).onPreviewKeyEvent {event ->
                if(event.type!=KeyEventType.KeyDown)return@onPreviewKeyEvent false
                val key=event.nativeKeyEvent
                when {
                    key.keyCode==android.view.KeyEvent.KEYCODE_DEL->{edit=edit.backspace();true}
                    key.isCtrlPressed && key.keyCode==android.view.KeyEvent.KEYCODE_V->{clipboard.getText()?.text?.let {edit=edit.insert(it)};true}
                    !key.isCtrlPressed && !key.isAltPressed && key.unicodeChar>=32 && Character.isValidCodePoint(key.unicodeChar) && key.keyCode !in setOf(android.view.KeyEvent.KEYCODE_DPAD_CENTER,android.view.KeyEvent.KEYCODE_ENTER)->{
                        edit=edit.insert(String(Character.toChars(key.unicodeChar)));true
                    }
                    else->false
                }
            },verticalArrangement=Arrangement.spacedBy(6.dp)) {
                label?.invoke()
                OutlinedTextField(TextFieldValue(edit.text,androidx.compose.ui.text.TextRange(edit.cursor)),{},
                    Modifier.fillMaxWidth().focusProperties {canFocus=false},readOnly=true,singleLine=true,visualTransformation=transformation)
                rows.forEach {row->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    row.forEach {char->val text=if(upper && !symbols)char.uppercase() else char.toString()
                        ConsoleButton(text,{edit=edit.insert(text)},Modifier.weight(1f),compact=true)
                    }
                }}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    ConsoleButton(if(upper)"abc" else "Shift",{upper=!upper},Modifier.weight(1f),compact=true)
                    ConsoleButton(if(symbols)"ABC" else "#+=",{symbols=!symbols},Modifier.weight(1f),compact=true)
                    ConsoleButton("Space",{edit=edit.insert(" ")},Modifier.weight(2f),compact=true)
                    ConsoleButton("⌫",{edit=edit.backspace()},Modifier.weight(1f),compact=true)
                }
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp,Alignment.End),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    ConsoleButton("←",{edit=edit.move(-1)},compact=true);ConsoleButton("→",{edit=edit.move(1)},compact=true)
                    ConsoleButton("Paste",{clipboard.getText()?.text?.let {edit=edit.insert(it)}},compact=true)
                    ConsoleButton("Clear",{edit=ConsoleEdit("")},compact=true)
                    ConsoleButton("Cancel",onDismiss,compact=true)
                    ConsoleButton("Done",{onDone(edit.text)},primary=true,compact=true)
                }
            }
        }
        }
        }
    }
}
