package app.lianxu.independent

/** Decimal single-image threshold and independent complete-request safety budget. */
internal object ImagePolicy {
    const val ORIGINAL_LIMIT=20_000_000
    const val LEGACY_ASSET_LIMIT=40_000_000
    const val REQUEST_LIMIT=32*1024*1024
    const val MAX_PIXELS=160_000_000L
    const val MAX_SIDE=65535
    const val MAX_IMAGES=64
    /** 默认高清轻压缩：普通照片长边上限、JPEG 质量阶梯软目标与超长截图保字上限。 */
    const val HD_LONG_EDGE=1920
    const val HD_SOFT_LIMIT=2_000_000
    const val LONG_SHOT_ASPECT=3.0
    const val LONG_SHOT_MAX_PIXELS=6_000_000L
    const val LONG_SHOT_MAX_EDGE=6144
    const val LONG_SHOT_SOFT_LIMIT=4_000_000
    val mimes=setOf("image/jpeg","image/png","image/webp")
    fun original(size:Long)=size in 1..ORIGINAL_LIMIT.toLong()
    fun encodedLength(size:Long)=4*((size+2)/3)
}
