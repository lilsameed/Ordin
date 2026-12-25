package com.example.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.model.UserProfile
import com.example.ui.components.ClassStepWizard
import com.example.viewmodel.TimetableViewModel

@Composable
fun ClassSelectionScreen(
    viewModel: TimetableViewModel,
    onBack: () -> Unit,
    onClassSelected: () -> Unit
) {
    val recentClasses by viewModel.recentClasses.collectAsState()
    val currentProfile by viewModel.userProfile.collectAsState()
    val currentStudent = currentProfile as? UserProfile.Student

    ClassStepWizard(
        viewModel = viewModel,
        initialStudent = currentStudent,
        recentClasses = recentClasses,
        onTeacherClick = null,
        onExitBack = onBack,
        onCompleted = onClassSelected
    )
}
