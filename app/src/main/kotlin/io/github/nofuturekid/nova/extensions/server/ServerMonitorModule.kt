package io.github.nofuturekid.nova.extensions.server

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import io.github.nofuturekid.nova.extensions.NovaExtension

@Module
@InstallIn(SingletonComponent::class)
internal abstract class ServerMonitorModule {
    @Binds @IntoSet abstract fun servers(extension: ServerMonitorExtension): NovaExtension
}
