import { Dialog } from '@capacitor/dialog'
import { AbsUpdater } from '@/plugins/capacitor'

// ABS Custom: shared in-app update flow (settings page button + check when the app opens)
export default {
  methods: {
    async absCustomInstallUpdate(update) {
      try {
        this.$toast.info(this.$getString('ToastAbsCustomDownloadingUpdate', [update.latestBuild]))
        const result = await AbsUpdater.installUpdate({ url: update.apkUrl })
        if (result?.status === 'permission_needed') {
          await Dialog.alert({
            title: this.$strings.HeaderAbsCustomUpdates,
            message: this.$strings.MessageAbsCustomAllowInstalls
          })
        }
      } catch (error) {
        console.error('[absCustomUpdate] install failed', error)
        this.$toast.error(error?.message || this.$strings.ToastAbsCustomUpdateFailed)
      }
    },
    async absCustomPromptForUpdate(update) {
      const { value } = await Dialog.confirm({
        title: this.$strings.HeaderAbsCustomUpdates,
        message: this.$getString('MessageAbsCustomUpdateAvailable', [update.latestBuild, update.currentBuild]),
        okButtonTitle: this.$strings.ButtonAbsCustomInstall,
        cancelButtonTitle: this.$strings.ButtonAbsCustomLater
      })
      if (value) await this.absCustomInstallUpdate(update)
      return value
    },
    absCustomOpenReleasesPage(url) {
      AbsUpdater.openUrl({ url: url || 'https://github.com/rabidpencil/audiobookshelf-app/releases' })
    }
  }
}
