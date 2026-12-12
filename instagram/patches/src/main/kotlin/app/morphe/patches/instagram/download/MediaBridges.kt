package app.morphe.patches.instagram.download

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.util.pandoGetter
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

internal const val MEDIA = "Lcom/instagram/feed/media/Media;"
internal const val USER = "Lcom/instagram/user/model/User;"
internal const val VIDEO_VERSION = "Lcom/instagram/api/schemas/VideoVersionIntf;"
internal const val PANDO_VIDEO_VERSION = "Lcom/instagram/api/schemas/ImmutablePandoVideoVersion;"
internal const val IMAGE_INFO = "Lcom/instagram/model/mediasize/ImageInfo;"
internal const val PANDO_IMAGE_INFO = "Lcom/instagram/model/mediasize/ImmutablePandoImageInfo;"
internal const val IMAGE_URL = "Lcom/instagram/common/typedurl/ImageUrl;"
internal const val PROFILE_PICTURE_INFO = "Lcom/instagram/model/mediasize/ProfilePicUrlInfo;"
internal const val INSTAGRAM_MEDIA = "$EXTENSION_PACKAGE/download/InstagramMedia;"

private data class Bridge(
    val name: String,
    val receiver: String,
    val call: String,
    val primitive: Boolean = false,
)

internal fun BytecodePatchContext.mediaBridges(patch: String): () -> Unit {
    val videoVersions = pandoGetter(patch, MEDIA, "video_versions", "Ljava/util/List;")
    val owner = pandoGetter(patch, MEDIA, "user", USER)
    val username = pandoGetter(patch, USER, "username", "Ljava/lang/String;")

    fun version(field: String, returns: String) =
        throughInterface(patch, VIDEO_VERSION, PANDO_VIDEO_VERSION, field, returns)

    return bridgeWriter(
        patch,
        listOf(
            Bridge("videoVersions", MEDIA, virtual(videoVersions)),
            Bridge("owner", MEDIA, virtual(owner)),
            Bridge("username", USER, virtual(username)),
            Bridge("versionUrl", VIDEO_VERSION, version("url", "Ljava/lang/String;")),
            Bridge("versionWidth", VIDEO_VERSION, version("width", "Ljava/lang/Integer;")),
            Bridge("versionHeight", VIDEO_VERSION, version("height", "Ljava/lang/Integer;")),
        ),
    )
}

internal fun BytecodePatchContext.imageBridges(patch: String): () -> Unit {
    val imageVersions = pandoGetter(patch, MEDIA, "image_versions2", IMAGE_INFO)
    return bridgeWriter(
        patch,
        listOf(
            Bridge("imageVersions", MEDIA, virtual(imageVersions)),
            Bridge("imageCandidates", IMAGE_INFO, throughInterface(patch, IMAGE_INFO, PANDO_IMAGE_INFO, "candidates", "Ljava/util/List;")),
            Bridge("candidateUrl", IMAGE_URL, kept(patch, IMAGE_URL, "getUrl", "Ljava/lang/String;")),
            Bridge("candidateWidth", IMAGE_URL, kept(patch, IMAGE_URL, "getWidth", "I"), primitive = true),
            Bridge("candidateHeight", IMAGE_URL, kept(patch, IMAGE_URL, "getHeight", "I"), primitive = true),
        ),
    )
}

internal fun BytecodePatchContext.carouselBridge(patch: String): () -> Unit {
    val carousel = pandoGetter(patch, MEDIA, "carousel_media", "Ljava/util/List;")
    return bridgeWriter(
        patch,
        listOf(Bridge("carouselMedia", MEDIA, virtual(carousel))),
    )
}

internal fun BytecodePatchContext.usernameBridge(patch: String): () -> Unit {
    val username = pandoGetter(patch, USER, "username", "Ljava/lang/String;")
    return bridgeWriter(
        patch,
        listOf(Bridge("username", USER, virtual(username))),
    )
}

internal fun BytecodePatchContext.profilePictureBridges(patch: String): () -> Unit {
    val shown = pandoGetter(patch, USER, "profile_pic_url", IMAGE_URL)
    val full = pandoGetter(patch, USER, "hd_profile_pic_url_info", PROFILE_PICTURE_INFO)
    val username = pandoGetter(patch, USER, "username", "Ljava/lang/String;")

    return bridgeWriter(
        patch,
        listOf(
            Bridge("profilePicture", USER, virtual(shown)),
            Bridge("fullSizeProfilePicture", USER, virtual(full)),
            Bridge("username", USER, virtual(username)),
            Bridge("profilePictureUrl", PROFILE_PICTURE_INFO, kept(patch, PROFILE_PICTURE_INFO, "getUrl", "Ljava/lang/String;")),
            Bridge("profilePictureWidth", PROFILE_PICTURE_INFO, kept(patch, PROFILE_PICTURE_INFO, "getWidth", "I"), primitive = true),
            Bridge("profilePictureHeight", PROFILE_PICTURE_INFO, kept(patch, PROFILE_PICTURE_INFO, "getHeight", "I"), primitive = true),
            Bridge("candidateUrl", IMAGE_URL, kept(patch, IMAGE_URL, "getUrl", "Ljava/lang/String;")),
            Bridge("candidateWidth", IMAGE_URL, kept(patch, IMAGE_URL, "getWidth", "I"), primitive = true),
            Bridge("candidateHeight", IMAGE_URL, kept(patch, IMAGE_URL, "getHeight", "I"), primitive = true),
        ),
    )
}

private fun virtual(getter: Method) =
    "invoke-virtual {p0}, ${getter.definingClass}->${getter.name}()${getter.returnType}"

internal fun BytecodePatchContext.throughInterface(
    patch: String,
    type: String,
    pando: String,
    field: String,
    returns: String,
): String {
    val impl = pandoGetter(patch, pando, field, returns)
    val intfMethods = anInterface(patch, type).methods
    val match = intfMethods.singleOrNull {
        it.name == impl.name && it.returnType == impl.returnType &&
            it.parameterTypes.map(Any::toString) == impl.parameterTypes.map(Any::toString)
    } ?: throw PatchException("$patch: $type has no ${impl.name}()$returns")
    return "invoke-interface {p0}, $type->${match.name}()$returns"
}

private fun BytecodePatchContext.kept(patch: String, type: String, name: String, returns: String): String {
    if (anInterface(patch, type).methods.none { it.name == name && it.parameterTypes.isEmpty() && it.returnType == returns }) {
        throw PatchException("$patch: $type has no $name()$returns")
    }
    return "invoke-interface {p0}, $type->$name()$returns"
}

private fun BytecodePatchContext.anInterface(patch: String, type: String) = classDefBy(type).also {
    if (!AccessFlags.INTERFACE.isSet(it.accessFlags)) throw PatchException("$patch: $type is not an interface")
}

private fun BytecodePatchContext.bridgeWriter(patch: String, bridges: List<Bridge>): () -> Unit {
    val target = classDefByOrNull(INSTAGRAM_MEDIA)
        ?: throw PatchException("$patch: missing $INSTAGRAM_MEDIA")
    for (b in bridges) {
        if (target.methods.none {
                it.name == b.name && AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.size == 1
            }
        ) {
            throw PatchException("$patch: $INSTAGRAM_MEDIA missing stub ${b.name}")
        }
    }
    return {
        val mutableTarget = mutableClassDefBy(INSTAGRAM_MEDIA)
        for (b in bridges) {
            val stub = mutableTarget.methods.single {
                it.name == b.name && AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.size == 1
            }
            mutableTarget.methods.remove(stub)
            val replaced = ImmutableMethod(
                stub.definingClass,
                stub.name,
                stub.parameters,
                stub.returnType,
                stub.accessFlags,
                stub.annotations,
                stub.hiddenApiRestrictions,
                ImmutableMethodImplementation(2, emptyList(), null, null),
            ).toMutable()
            val ret = if (b.primitive) "return p0" else "return-object p0"
            val mov = if (b.primitive) "move-result p0" else "move-result-object p0"
            replaced.addInstructions(
                0,
                """
                    check-cast p0, ${b.receiver}
                    ${b.call}
                    $mov
                    $ret
                """,
            )
            mutableTarget.methods.add(replaced)
        }
    }
}
