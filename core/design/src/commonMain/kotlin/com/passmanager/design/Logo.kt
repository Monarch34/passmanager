package com.passmanager.design

/** How the shield is framed, the same wherever it is drawn. */
public object Logo {

    /** The shield's share of its square, `50.25 / 72`: Android launchers show the central 72×72 of the 108×108 icon canvas. */
    public const val FILL_FRACTION: Float = 0.697917f

    /** A percentage, so that the plate keeps its shape from 32 dp to 112 dp. */
    public const val PLATE_RADIUS_PERCENT: Int = 25
}
