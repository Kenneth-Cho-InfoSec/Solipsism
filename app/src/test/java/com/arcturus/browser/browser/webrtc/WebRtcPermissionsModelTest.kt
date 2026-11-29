package com.arcturus.browser.browser.webrtc

import android.net.Uri
import android.webkit.PermissionRequest
import com.nhaarman.mockito_kotlin.*
import com.arcturus.browser.preference.SitePermissionStore
import org.junit.Test

/**
 * Unit test for [WebRtcPermissionsModel].
 */
class WebRtcPermissionsModelTest {

    private val permissionsView = mock<WebRtcPermissionsView>()

    private val allCaptureResources = arrayOf(
        PermissionRequest.RESOURCE_AUDIO_CAPTURE,
        PermissionRequest.RESOURCE_VIDEO_CAPTURE
    )

    private fun mockUriForHost(host: String): Uri {
        val mock = mock<Uri>()
        whenever(mock.host).then { host }
        whenever(mock.toString()).thenReturn("https://$host")

        return mock
    }

    private fun stubResourceGrant(granted: Boolean) {
        whenever(permissionsView.requestResources(any(), any(), any())).then {
            it.getArgument<(Boolean) -> Unit>(2).invoke(granted)
        }
    }

    private fun stubPermissionGrant(granted: Boolean) {
        whenever(permissionsView.requestPermissions(any(), any())).then {
            it.getArgument<(Boolean) -> Unit>(1).invoke(granted)
        }
    }

    private fun mockRequest(
        resources: Array<String> = allCaptureResources,
        host: String = "test.com"
    ): PermissionRequest {
        val request = mock<PermissionRequest>()
        whenever(request.origin).then { mockUriForHost(host) }
        whenever(request.resources).then { resources }
        return request
    }

    @Test
    fun `requestPermission with resource denial denies request`() {
        val model = WebRtcPermissionsModel(mock<SitePermissionStore>())
        stubResourceGrant(false)

        val request = mockRequest()

        model.requestPermission(request, permissionsView)

        verify(permissionsView).requestResources(any(), any(), any())
        verifyNoMoreInteractions(permissionsView)

        verify(request).deny()
        verify(request, never()).grant(any())
    }

    @Test
    fun `requestPermission with resource grant and permission denial denies request`() {
        val model = WebRtcPermissionsModel(mock<SitePermissionStore>())
        stubResourceGrant(true)
        stubPermissionGrant(false)

        val request = mockRequest()

        model.requestPermission(request, permissionsView)

        verify(permissionsView).requestResources(any(), any(), any())
        verify(permissionsView).requestPermissions(any(), any())
        verifyNoMoreInteractions(permissionsView)

        verify(request).deny()
        verify(request, never()).grant(any())
    }

    @Test
    fun `requestPermission with resource and permission grant grants request`() {
        val model = WebRtcPermissionsModel(mock<SitePermissionStore>())
        stubResourceGrant(true)
        stubPermissionGrant(true)

        val request = mockRequest(allCaptureResources)

        model.requestPermission(request, permissionsView)

        verify(permissionsView).requestResources(any(), any(), any())
        verify(permissionsView).requestPermissions(any(), any())
        verifyNoMoreInteractions(permissionsView)

        verify(request).grant(allCaptureResources)
        verify(request, never()).deny()
    }

    @Test
    fun `requestPermission with pre-granted resources and permission grant grants request`() {
        val model = WebRtcPermissionsModel(mock<SitePermissionStore>())
        stubResourceGrant(true)
        stubPermissionGrant(true)

        val firstRequest = mockRequest(allCaptureResources)

        model.requestPermission(firstRequest, permissionsView)

        verify(permissionsView).requestResources(any(), any(), any())
        verify(permissionsView).requestPermissions(any(), any())
        verifyNoMoreInteractions(permissionsView)

        verify(firstRequest).grant(allCaptureResources)
        verify(firstRequest, never()).deny()

        // Set up the second request with a subset of resources
        val secondRequestedResources = arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        val secondRequest = mockRequest(secondRequestedResources)

        model.requestPermission(secondRequest, permissionsView)

        verify(permissionsView, times(2)).requestPermissions(any(), any())
        verifyNoMoreInteractions(permissionsView)
        verify(secondRequest).grant(secondRequestedResources)
        verify(secondRequest, never()).deny()
    }

    @Test
    fun `requestPermission with pre-granted resources and permission denial denies request`() {
        val model = WebRtcPermissionsModel(mock<SitePermissionStore>())
        stubResourceGrant(true)
        stubPermissionGrant(true)

        val firstRequest = mockRequest(allCaptureResources)

        model.requestPermission(firstRequest, permissionsView)

        verify(permissionsView).requestResources(any(), any(), any())
        verify(permissionsView).requestPermissions(any(), any())
        verifyNoMoreInteractions(permissionsView)

        verify(firstRequest).grant(allCaptureResources)
        verify(firstRequest, never()).deny()

        // Set up the second request with a subset of resources
        val secondRequest = mockRequest(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))

        stubPermissionGrant(false)

        model.requestPermission(secondRequest, permissionsView)

        verify(permissionsView, times(2)).requestPermissions(any(), any())
        verifyNoMoreInteractions(permissionsView)
        verify(secondRequest).deny()
        verify(secondRequest, never()).grant(any())
    }

    @Test
    fun `requestPermission with permission grant after multiple grants`() {
        val model = WebRtcPermissionsModel(mock<SitePermissionStore>())
        stubResourceGrant(true)
        stubPermissionGrant(true)

        val firstRequestedResources = arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        val firstRequest = mockRequest(firstRequestedResources)

        model.requestPermission(firstRequest, permissionsView)

        verify(permissionsView).requestResources(any(), any(), any())
        verify(permissionsView).requestPermissions(any(), any())
        verifyNoMoreInteractions(permissionsView)

        verify(firstRequest).grant(firstRequestedResources)
        verify(firstRequest, never()).deny()

        // Set up the second request with a superset of resources
        val secondRequest = mockRequest(allCaptureResources)

        model.requestPermission(secondRequest, permissionsView)

        verify(permissionsView, times(2)).requestResources(any(), any(), any())
        verify(permissionsView, times(2)).requestPermissions(any(), any())
        verifyNoMoreInteractions(permissionsView)
        verify(secondRequest).grant(allCaptureResources)
        verify(secondRequest, never()).deny()

        // Set up the third request with a subset of resources
        val thirdRequest = mockRequest(allCaptureResources)

        model.requestPermission(thirdRequest, permissionsView)

        verify(permissionsView, times(2)).requestResources(any(), any(), any())
        verify(permissionsView, times(3)).requestPermissions(any(), any())
        verifyNoMoreInteractions(permissionsView)
        verify(thirdRequest).grant(allCaptureResources)
        verify(thirdRequest, never()).deny()
    }
}
