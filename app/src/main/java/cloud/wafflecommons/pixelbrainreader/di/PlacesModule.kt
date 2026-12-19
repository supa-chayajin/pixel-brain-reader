package cloud.wafflecommons.pixelbrainreader.di

import cloud.wafflecommons.pixelbrainreader.data.places.AndroidPlaceLocator
import cloud.wafflecommons.pixelbrainreader.data.places.PlaceLocator
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** The day's places (15.0's EC): Android's fused location and Geocoder behind [PlaceLocator]. */
@Module
@InstallIn(SingletonComponent::class)
abstract class PlacesModule {

    @Binds
    abstract fun placeLocator(locator: AndroidPlaceLocator): PlaceLocator
}
