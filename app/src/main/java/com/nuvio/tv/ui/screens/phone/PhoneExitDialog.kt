package com.nuvio.tv.ui.screens.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.touch.Dialog

/** Game Finder phone app: "Exit GAME FINDER + TV?" with Exit and Stay buttons. */
@Composable
fun PhoneExitDialog(onExit: () -> Unit, onStay: () -> Unit) {
    val yellow = Color(0xFFFFCC00)
    Dialog(onDismissRequest = onStay) {
        Column(
            modifier = Modifier
                .width(360.dp)
                .background(Color(0xFF141414), RoundedCornerShape(22.dp))
                .border(1.dp, yellow.copy(alpha = 0.4f), RoundedCornerShape(22.dp))
                .padding(horizontal = 26.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Exit GAME FINDER + TV?", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("You can come back any time.", color = Color(0xFFB8B8B8), fontSize = 15.sp)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedButton(
                    onClick = onStay,
                    shape = RoundedCornerShape(24.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF555555)),
                    modifier = Modifier.width(140.dp).height(48.dp)
                ) { Text("Stay", color = Color.White, fontSize = 17.sp) }
                Button(
                    onClick = onExit,
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = yellow, contentColor = Color.Black),
                    modifier = Modifier.width(140.dp).height(48.dp)
                ) { Text("Exit", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
