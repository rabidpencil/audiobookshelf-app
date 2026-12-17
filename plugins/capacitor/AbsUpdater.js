import { registerPlugin, WebPlugin } from '@capacitor/core'

// ABS Custom in-app updater (Android only). The web version just reports no updates.
class AbsUpdaterWeb extends WebPlugin {
  async getBuildInfo() {
    return { currentBuild: 0, releasesPageUrl: 'https://github.com/rabidpencil/audiobookshelf-app/releases' }
  }

  async checkForUpdate() {
    return { currentBuild: 0, latestBuild: 0, updateAvailable: false, releasesPageUrl: 'https://github.com/rabidpencil/audiobookshelf-app/releases' }
  }

  async installUpdate() {
    return { status: 'unsupported' }
  }

  async openUrl({ url }) {
    window.open(url, '_blank')
  }
}

const AbsUpdater = registerPlugin('AbsUpdater', {
  web: () => new AbsUpdaterWeb()
})

export { AbsUpdater }
