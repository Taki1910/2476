<script setup lang="ts">
import { reactive, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { api } from '../api'
import { errorCopy } from '../format'
import { messageLabel, t } from '../i18n'
import { loginDestination, safeReturnTo, signIn } from '../session'

const route = useRoute()
const router = useRouter()
const form = reactive({ login: '', password: '', confirmation: '', busy: false, error: '' })
const showPassword = ref(false)
const showConfirmation = ref(false)

async function submit() {
  form.error = ''
  if (form.password !== form.confirmation) { form.error = t('Passwords do not match.'); return }
  form.busy = true
  try {
    await api.register(form.login.trim(), form.password)
    const account = await signIn(form.login.trim(), form.password)
    form.password = form.confirmation = ''
    await router.replace(loginDestination(route.query.returnTo, account))
  } catch (error) { form.error = errorCopy(error) }
  finally { form.busy = false }
}
</script>

<template>
  <div class="auth-page">
    <div class="login-shell">
      <aside class="login-visual">
        <img src="/products/after-dark-1200.webp" alt="" width="1200" height="900" class="login-visual-media" />
        <div class="login-visual-caption">
          <p class="login-visual-brand">Shoe Commerce</p>
          <p>{{ t('Choose the shoe.') }} {{ t('Then the size.') }}</p>
        </div>
      </aside>
      <form class="login-form" aria-labelledby="register-title" @submit.prevent="submit">
        <h1 id="register-title">{{ t('Create account') }}</h1>
        <label for="register-login">{{ t('Email or login') }}</label>
        <input id="register-login" v-model="form.login" autocomplete="username" minlength="3" maxlength="254" pattern="[A-Za-z0-9._@+\-]{3,254}" required aria-describedby="register-hint" />
        <small id="register-hint">{{ t('3–254 characters: letters, numbers, . _ @ + −') }}</small>
        <label for="register-password">{{ t('Password') }}</label>
        <div class="password-field">
          <input id="register-password" v-model="form.password" :type="showPassword ? 'text' : 'password'" autocomplete="new-password" minlength="12" maxlength="72" required :aria-describedby="form.error ? 'register-password-hint register-error' : 'register-password-hint'" />
          <button type="button" class="password-toggle" :aria-pressed="showPassword" :aria-label="t(showPassword ? 'Hide password' : 'Show password')" @click="showPassword = !showPassword">{{ t(showPassword ? 'Hide' : 'Show') }}</button>
        </div>
        <small id="register-password-hint">{{ t('At least 12 characters.') }} ({{ form.password.length }}/12)</small>
        <label for="register-confirmation">{{ t('Confirm password') }}</label>
        <div class="password-field">
          <input id="register-confirmation" v-model="form.confirmation" :type="showConfirmation ? 'text' : 'password'" autocomplete="new-password" minlength="12" maxlength="72" required :aria-describedby="form.error ? 'register-error' : undefined" />
          <button type="button" class="password-toggle" :aria-pressed="showConfirmation" :aria-label="t(showConfirmation ? 'Hide confirm password' : 'Show confirm password')" @click="showConfirmation = !showConfirmation">{{ t(showConfirmation ? 'Hide' : 'Show') }}</button>
        </div>
        <p v-if="form.error" id="register-error" class="form-error" role="alert">{{ messageLabel(form.error) }}</p>
        <button class="primary-button" type="submit" :disabled="form.busy">{{ t(form.busy ? 'Creating account…' : 'Create account') }}</button>
        <p class="auth-alternate">{{ t('Already have an account?') }} <RouterLink :to="{ path: '/login', query: { returnTo: safeReturnTo(route.query.returnTo) } }">{{ t('Sign in') }}</RouterLink></p>
      </form>
    </div>
  </div>
</template>
