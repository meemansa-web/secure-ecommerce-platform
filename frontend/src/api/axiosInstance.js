import axios from 'axios'

const rawBaseUrl = (import.meta.env.VITE_API_BASE_URL || '').trim()
const baseURL = rawBaseUrl.replace(/\/+$/, '')

let lastAuthExpiredEventAt = 0

export const extractApiErrorMessage = (error, fallbackMessage = 'An unexpected error occurred.') => {
  if (!error) return fallbackMessage
  if (!error.response) {
    return 'Unable to reach the server. Please check your connection and try again.'
  }

  const { status, data } = error.response
  const serverMessage = data?.message || data?.error

  if (status === 400) return serverMessage || 'Invalid request. Please check your input.'
  if (status === 401) return serverMessage || 'Your session has expired. Please sign in again.'
  if (status === 403) return serverMessage || 'You do not have permission to perform this action.'
  if (status === 404) return serverMessage || 'The requested resource could not be found.'
  if (status === 409) return serverMessage || 'This resource already exists or conflicts with current state.'
  if (status === 429) return serverMessage || 'Too many requests. Please wait a moment and try again.'
  if (status >= 500) return 'A server error occurred. Please try again later.'
  return serverMessage || fallbackMessage
}

const axiosInstance = axios.create({
  baseURL,
  headers: {
    'Content-Type': 'application/json',
  },
  timeout: 15000,
})

// Request interceptor to automatically attach JWT Bearer token
axiosInstance.interceptors.request.use(
  (config) => {
    const token = localStorage.getItem('token')
    if (token) {
      if (token.startsWith('google_jwt_') || token.startsWith('otp_jwt_')) {
        // Purge legacy mock token from browser storage
        localStorage.removeItem('token')
        localStorage.removeItem('user')
      } else {
        config.headers.Authorization = `Bearer ${token}`
      }
    }
    return config
  },
  (error) => Promise.reject(error)
)

// Response interceptor to handle 401 vs 403/400/404/409/429/500 cleanly
axiosInstance.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error.response?.status
    const requestUrl = error.config?.url || ''
    const isAuthCredentialAttempt =
      requestUrl.includes('/api/auth/login') ||
      requestUrl.includes('/api/auth/register') ||
      requestUrl.includes('/api/auth/otp/')

    // On 401 for authenticated API calls, clear invalid/expired session and notify AuthContext.
    // Never destroy valid sessions on 403 Forbidden or 500/network errors.
    if (status === 401 && !isAuthCredentialAttempt) {
      localStorage.removeItem('token')
      localStorage.removeItem('user')
      if (typeof window !== 'undefined') {
        const now = Date.now()
        if (now - lastAuthExpiredEventAt > 500) {
          lastAuthExpiredEventAt = now
          window.dispatchEvent(new CustomEvent('nivora:auth-expired'))
        }
      }
    }

    error.userMessage = extractApiErrorMessage(error)
    return Promise.reject(error)
  }
)

export default axiosInstance
