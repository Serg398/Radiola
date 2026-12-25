package com.example.sdr.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.sdr.R
import com.example.sdr.ui.theme.RadiolaColors as C

@Composable
internal fun DeleteConfirmation(title: String, description: String, onDismiss: () -> Unit, onDelete: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(240.dp).background(C.surface, RoundedCornerShape(10.dp))
            .border(.5.dp, C.border.copy(alpha = .7f), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = C.text, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
            Text(description, color = C.secondaryText, fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Box(Modifier.fillMaxWidth().height(.5.dp).background(C.border.copy(alpha = .5f)))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.height(30.dp).clickable(role = Role.Button, onClick = onDismiss)
                    .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.ui_cancel), color = C.secondaryText, fontSize = 12.sp)
                }
                Box(Modifier.height(30.dp).background(C.warning.copy(alpha = .1f), RoundedCornerShape(4.dp))
                    .clickable(role = Role.Button, onClick = onDelete).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.ui_delete), color = C.warning, fontSize = 12.sp)
                }
            }
        }
    }
}
