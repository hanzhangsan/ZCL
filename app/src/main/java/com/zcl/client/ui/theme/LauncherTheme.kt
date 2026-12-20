package com.zcl.client

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore

// Shared with the native launcher bridge.
internal val Context.visualStore by preferencesDataStore("launcher_appearance")
