package com.contacts.phone.sms.call.blocker.ui.common

import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.contacts.phone.sms.call.blocker.di.AppContainer
import com.contacts.phone.sms.call.blocker.di.container

/** A fragment's ViewModel built from the app container; the handle holds the fragment's nav arguments. */
inline fun <reified VM : ViewModel> Fragment.appViewModel(noinline make: AppContainer.(SavedStateHandle) -> VM) =
    viewModels<VM> { viewModelFactory { initializer { requireContext().container.make(createSavedStateHandle()) } } }
