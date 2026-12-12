package cloud.wafflecommons.pixelbrainreader.di

import cloud.wafflecommons.pixelbrainreader.data.wear.PlayWatchTransport
import cloud.wafflecommons.pixelbrainreader.data.wear.WatchTransport
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** The watch companion's bridge (v14, WO2): the Data Layer through Play services. */
@Module
@InstallIn(SingletonComponent::class)
abstract class WearModule {

    @Binds
    abstract fun watchTransport(transport: PlayWatchTransport): WatchTransport
}
