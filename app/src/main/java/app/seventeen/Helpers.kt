package app.seventeen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class CatEdit(val id: String, name: String, hours: String, weight: String) {
    var name by mutableStateOf(name); var hours by mutableStateOf(hours); var weight by mutableStateOf(weight)
}

fun trimNum(d: Double): String = if (d == Math.floor(d)) d.toLong().toString() else d.toString()
