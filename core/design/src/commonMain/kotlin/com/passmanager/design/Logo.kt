package com.passmanager.design

/**
 * How the mark is framed, wherever it is drawn.
 *
 * The shield is one drawing; what differs between an Android launcher icon, an in-application
 * header and a desktop window icon is only the square it is placed in. These two numbers are that
 * placement, and they are shared for the same reason [LogoPalette] is: four surfaces that are
 * nearly the same lockup look like four products, and the owner notices.
 */
public object Logo {

    /**
     * The shield's share of the square it is centred in: `50.25 / 72`.
     *
     * A launcher masks the 108×108 adaptive canvas down to its central 72×72, so that masked
     * square — not the whole canvas — is what anyone actually sees. Giving the same ratio to a
     * `ContentScale.Fit` of the 280:335 art reproduces the launcher's framing exactly, so the
     * icon on the home screen and the mark on the lock screen are the same picture at two sizes.
     */
    public const val FILL_FRACTION: Float = 0.697917f

    /**
     * The plate's corner radius, as a percentage of its own size rather than in dp.
     *
     * The mark is drawn from 32 dp in a header to 112 dp on the lock screen. An absolute radius
     * that looks right at the large end reads as a circle at the small one; a percentage keeps
     * one silhouette across all of them.
     */
    public const val PLATE_RADIUS_PERCENT: Int = 25
}
