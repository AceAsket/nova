package io.github.nofuturekid.nova.extensions.local

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import io.github.nofuturekid.nova.extensions.NovaExtension

@Module
@InstallIn(SingletonComponent::class)
internal abstract class LocalExtensionsModule {
    @Binds @IntoSet abstract fun favorites(extension: FavoritesExtension): NovaExtension
    @Binds @IntoSet abstract fun disks(extension: DiskMonitorExtension): NovaExtension
    @Binds @IntoSet abstract fun history(extension: HistoryExtension): NovaExtension
    @Binds @IntoSet abstract fun compose(extension: ComposeExtension): NovaExtension
}
