package com.shubham.photoresizer.core.common.ads

/**
 * Ads remain strictly behind this interface and feature flag.
 * MVP ships ad-free with [NoOpAdsController] and zero INTERNET permission.
 */
interface AdsController {
    val isBannerEnabledOnHome: Boolean
    fun initializeIfEligible()
}

object NoOpAdsController : AdsController {
    override val isBannerEnabledOnHome: Boolean = false
    override fun initializeIfEligible() = Unit
}
