package io.github.nofuturekid.nova.extensions.local

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import io.github.nofuturekid.nova.extensions.NovaExtension

@Module
@InstallIn(SingletonComponent::class)
internal abstract class FavoritesModule {
    @Binds @IntoSet abstract fun favorites(extension: FavoritesExtension): NovaExtension
}
