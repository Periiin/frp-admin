import { computed, readonly, ref } from 'vue'

export type DeviceType = 'mobile' | 'tablet' | 'desktop'

const PHONE_UA =
  /iPhone|iPod|Windows Phone|IEMobile|BlackBerry|Opera Mini|Opera Mobi|Mobile|Android.*Mobile|HarmonyOS.*Mobile/i
const TABLET_UA = /iPad|Tablet|PlayBook|Silk|Android(?!.*Mobile)/i

export function detectDeviceType(ua?: string): DeviceType {
  if (typeof window !== 'undefined') {
    const forced = new URLSearchParams(window.location.search).get('device')?.toLowerCase()
    if (forced === 'mobile' || forced === 'tablet' || forced === 'desktop') {
      return forced
    }
  }
  const userAgent = ua ?? (typeof navigator !== 'undefined' ? navigator.userAgent : '')
  if (TABLET_UA.test(userAgent)) {
    return 'tablet'
  }
  if (PHONE_UA.test(userAgent)) {
    return 'mobile'
  }
  // iPadOS 13+ 默认使用 Macintosh 桌面 UA，通过触控点数辅助识别
  if (typeof navigator !== 'undefined'
    && navigator.platform === 'MacIntel'
    && navigator.maxTouchPoints > 1) {
    return 'tablet'
  }
  return 'desktop'
}

const deviceType = ref<DeviceType>(
  typeof window === 'undefined' ? 'desktop' : detectDeviceType()
)

if (typeof document !== 'undefined') {
  const root = document.documentElement
  root.classList.remove('device-mobile', 'device-tablet', 'device-desktop')
  root.classList.add(`device-${deviceType.value}`)
  root.dataset.device = deviceType.value
}

export function useDevice() {
  const isMobile = computed(() => deviceType.value === 'mobile')
  const isTablet = computed(() => deviceType.value === 'tablet')
  const isDesktop = computed(() => deviceType.value === 'desktop')
  const isHandheld = computed(() => isMobile.value || isTablet.value)
  return {
    deviceType: readonly(deviceType),
    isMobile,
    isTablet,
    isDesktop,
    isHandheld
  }
}
