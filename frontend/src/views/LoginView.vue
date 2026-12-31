<script setup lang="ts">
import { computed, reactive, ref, shallowRef } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { t } from '../i18n'
import { ApiError } from '../api'
import { errorCopy } from '../format'
import { loginDestination, safeReturnTo, signIn } from '../session'

const route = useRoute()
const router = useRouter()
const form = reactive({ login: typeof route.query.login === 'string' ? route.query.login : '', password: '', busy: false })
const showPassword = ref(false)
const failure = shallowRef<unknown>()
const errorMessage = computed(() => failure.value === undefined ? '' : failure.value instanceof ApiError && failure.value.status === 401
  ? t('Sign-in failed. Check your account details and try again.') : errorCopy(failure.value))

async function submit() {
  form.busy = true
  failure.value = undefined
  try {
    const account = await signIn(form.login.trim(), form.password)
    form.password = ''
    await router.replace(loginDestination(route.query.returnTo, account))
  } catch (error) {
    failure.value = error
  } finally { form.busy = false }
}
</script>

<template>
  <div class="auth-page">
    <div class="login-shell">
      <aside class="login-visual">
        <img src="/products/court-classic-1200.webp" alt="" width="1200" height="900" class="login-visual-media" />
        <div class="login-visual-caption">
          <p class="login-visual-brand">Shoe Commerce</p>
          <p>{{ t('You need to sign in to continue.') }}</p>
        </div>
      </aside>
      <form class="login-form" aria-labelledby="login-title" @submit.prevent="submit">
        <h1 id="login-title">{{ t('Sign in') }}</h1>
        <p v-if="route.query.reason === 'expired'" class="auth-status" role="status">{{ t('Your session has ended. Sign in again to continue.') }}</p>
        <label for="username">{{ t('Email or login') }}</label>
        <input id="username" v-model="form.login" name="username" autocomplete="username" maxlength="254" required :aria-describedby="errorMessage ? 'login-error' : undefined" />
        <label for="password">{{ t('Password') }}</label>
        <div class="password-field">
          <input id="password" v-model="form.password" name="password" :type="showPassword ? 'text' : 'password'" autocomplete="current-password" required :aria-describedby="errorMessage ? 'login-error' : undefined" />
          <button type="button" class="password-toggle" :aria-pressed="showPassword" :aria-label="t(showPassword ? 'Hide password' : 'Show password')" @click="showPassword = !showPassword">{{ t(showPassword ? 'Hide' : 'Show') }}</button>
        </div>
        <p v-if="errorMessage" id="login-error" class="form-error" role="alert">{{ errorMessage }}</p>
        <button class="primary-button" type="submit" :disabled="form.busy">{{ t(form.busy ? 'Signing in…' : 'Sign in') }}</button>
        <p class="auth-alternate">{{ t('New to Shoe Commerce?') }} <RouterLink :to="{ path: '/register', query: { returnTo: safeReturnTo(route.query.returnTo) } }">{{ t('Register') }}</RouterLink></p>
      </form>
    </div>
  </div>
</template>
