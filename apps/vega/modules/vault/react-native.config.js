module.exports = {
  dependency: {
    platforms: {
      kepler: {
        autolink: {
          PlysVault: {
            libraryName: 'libPlysVault.so',
            linkDynamic: true,
            provider: 'application',
            components: [],
            turbomodules: ['PlysVault'],
          },
        },
      },
    },
  },
};
