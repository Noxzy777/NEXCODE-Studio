package com.x4r.nexcode.feature.editor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.9.9, Equipe D (M-07): the preview serves only real web assets to the
 * project's own JavaScript. Dotfiles, credential files and non-asset types
 * are never served, even if they were staged.
 */
class PreviewAssetPolicyTest {

    @Test fun `web assets are servable`() {
        assertTrue(PreviewAssetPolicy.isServableAsset("index.html"))
        assertTrue(PreviewAssetPolicy.isServableAsset("page.htm"))
        assertTrue(PreviewAssetPolicy.isServableAsset("styles/main.css"))
        assertTrue(PreviewAssetPolicy.isServableAsset("app.js"))
        assertTrue(PreviewAssetPolicy.isServableAsset("lib/module.mjs"))
        assertTrue(PreviewAssetPolicy.isServableAsset("data.json"))
        assertTrue(PreviewAssetPolicy.isServableAsset("data.json.map"))
        assertTrue(PreviewAssetPolicy.isServableAsset("README.md"))
        assertTrue(PreviewAssetPolicy.isServableAsset("notes.txt"))
        assertTrue(PreviewAssetPolicy.isServableAsset("img/logo.png"))
        assertTrue(PreviewAssetPolicy.isServableAsset("img/photo.jpg"))
        assertTrue(PreviewAssetPolicy.isServableAsset("img/anim.gif"))
        assertTrue(PreviewAssetPolicy.isServableAsset("img/hero.webp"))
        assertTrue(PreviewAssetPolicy.isServableAsset("img/favicon.ico"))
        assertTrue(PreviewAssetPolicy.isServableAsset("img/diagram.svg"))
        assertTrue(PreviewAssetPolicy.isServableAsset("fonts/a.woff"))
        assertTrue(PreviewAssetPolicy.isServableAsset("fonts/a.woff2"))
        assertTrue(PreviewAssetPolicy.isServableAsset("fonts/a.ttf"))
        assertTrue(PreviewAssetPolicy.isServableAsset("fonts/a.otf"))
        assertTrue(PreviewAssetPolicy.isServableAsset("audio/sound.mp3"))
        assertTrue(PreviewAssetPolicy.isServableAsset("video/clip.mp4"))
        assertTrue(PreviewAssetPolicy.isServableAsset("wasm/mod.wasm"))
    }

    @Test fun `extension matching is case-insensitive`() {
        assertTrue(PreviewAssetPolicy.isServableAsset("STYLE.CSS"))
        assertTrue(PreviewAssetPolicy.isServableAsset("Img/Logo.PNG"))
        assertTrue(PreviewAssetPolicy.isServableAsset("page.HTML"))
    }

    @Test fun `dotfiles are never servable`() {
        assertFalse(PreviewAssetPolicy.isServableAsset(".env"))
        assertFalse(PreviewAssetPolicy.isServableAsset(".env.production"))
        assertFalse(PreviewAssetPolicy.isServableAsset("config/.env"))
        assertFalse(PreviewAssetPolicy.isServableAsset(".ssh/id_rsa"))
        assertFalse(PreviewAssetPolicy.isServableAsset(".hidden/app.js"))
        assertFalse(PreviewAssetPolicy.isServableAsset("a/b/.git/config"))
        assertFalse(PreviewAssetPolicy.isServableAsset(".well-known/asset.json"))
    }

    @Test fun `credential and non-asset files are never servable`() {
        assertFalse(PreviewAssetPolicy.isServableAsset("key.pem"))
        assertFalse(PreviewAssetPolicy.isServableAsset("app.keystore"))
        assertFalse(PreviewAssetPolicy.isServableAsset("secrets.json"))
        assertFalse(PreviewAssetPolicy.isServableAsset("service-account.json"))
        assertFalse(PreviewAssetPolicy.isServableAsset("archive.zip"))
        assertFalse(PreviewAssetPolicy.isServableAsset("lib.so"))
        assertFalse(PreviewAssetPolicy.isServableAsset("app.apk"))
        assertFalse(PreviewAssetPolicy.isServableAsset("data.db"))
    }

    @Test fun `extensionless and malformed paths are never servable`() {
        assertFalse(PreviewAssetPolicy.isServableAsset("README"))
        assertFalse(PreviewAssetPolicy.isServableAsset(""))
        assertFalse(PreviewAssetPolicy.isServableAsset("file.tar.gz"))
        assertFalse(PreviewAssetPolicy.isServableAsset("../.env"))
        assertFalse(PreviewAssetPolicy.isServableAsset("a/../secret.txt"))
        assertFalse(PreviewAssetPolicy.isServableAsset("."))
        assertFalse(PreviewAssetPolicy.isServableAsset("dir/"))
    }
}
