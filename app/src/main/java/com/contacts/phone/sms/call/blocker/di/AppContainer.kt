package com.contacts.phone.sms.call.blocker.di

import android.content.Context
import android.telephony.PhoneNumberUtils
import com.contacts.phone.sms.call.blocker.ContactsApp
import com.contacts.phone.sms.call.blocker.data.local.BlockStore
import com.contacts.phone.sms.call.blocker.data.local.SettingsStore
import com.contacts.phone.sms.call.blocker.data.remote.ContactSaverClient
import com.contacts.phone.sms.call.blocker.data.repository.CallLogRepositoryImpl
import com.contacts.phone.sms.call.blocker.data.repository.CallerDirectoryRepositoryImpl
import com.contacts.phone.sms.call.blocker.data.repository.ContactsRepositoryImpl
import com.contacts.phone.sms.call.blocker.data.repository.NumberInfoRepositoryImpl
import com.contacts.phone.sms.call.blocker.data.source.NumberInfoSource
import com.contacts.phone.sms.call.blocker.data.source.PhoneDataSource
import com.contacts.phone.sms.call.blocker.domain.repository.BlockListRepository
import com.contacts.phone.sms.call.blocker.domain.repository.CallLogRepository
import com.contacts.phone.sms.call.blocker.domain.repository.CallerDirectoryRepository
import com.contacts.phone.sms.call.blocker.domain.repository.CallSessionRepository
import com.contacts.phone.sms.call.blocker.domain.repository.ContactsRepository
import com.contacts.phone.sms.call.blocker.domain.repository.NumberInfoRepository
import com.contacts.phone.sms.call.blocker.domain.repository.SettingsRepository
import com.contacts.phone.sms.call.blocker.domain.usecase.FilterCallsUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.FindContactUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.FrequentContactsUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.GetCallLogUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.GetQuickDialUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.GetContactsUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.GetNumberInfoUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.KeypadMatchUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.LookupNumberUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.SearchContactsUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.SetContactSharingUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.SyncContactsUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.ToggleFavoriteUseCase

/** Manual DI: one per process. Builds data → domain once; ViewModels, the call receiver and the overlay take from here. */
class AppContainer(context: Context) {
    private val store = SettingsStore(context)
    private val phone = PhoneDataSource(context)

    val settings: SettingsRepository = store
    val blocks: BlockListRepository = BlockStore(context)
    val callSession: CallSessionRepository = store
    val contactsRepo: ContactsRepository = ContactsRepositoryImpl(phone)
    val callLogRepo: CallLogRepository = CallLogRepositoryImpl(phone)
    private val numberSource = NumberInfoSource(context)
    private val numberInfoRepo: NumberInfoRepository = NumberInfoRepositoryImpl(numberSource, store)
    private val directory: CallerDirectoryRepository = CallerDirectoryRepositoryImpl(context, { ContactSaverClient.api }, numberSource, store)

    val getContacts get() = GetContactsUseCase(contactsRepo)
    val getCallLog get() = GetCallLogUseCase(callLogRepo)
    val getQuickDial get() = GetQuickDialUseCase(settings, contactsRepo)
    val toggleFavorite get() = ToggleFavoriteUseCase(contactsRepo)
    val findContact get() = FindContactUseCase(contactsRepo)
    val lookupNumber get() = LookupNumberUseCase(numberInfoRepo, contactsRepo, directory)
    /** Single instance: it holds the lock that keeps the upload to one request. */
    val syncContacts by lazy { SyncContactsUseCase(contactsRepo, directory, settings) }
    val setContactSharing get() = SetContactSharingUseCase(settings, directory, syncContacts)
    val filterCalls get() = FilterCallsUseCase()
    val searchContacts get() = SearchContactsUseCase()
    val keypadMatch get() = KeypadMatchUseCase()
    val numberInfo get() = GetNumberInfoUseCase(numberInfoRepo)
    val frequentContacts get() = FrequentContactsUseCase()
}

val Context.container: AppContainer get() = (applicationContext as ContactsApp).container
