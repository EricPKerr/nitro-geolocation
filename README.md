# nitro-geolocation

Native geolocation for [NitroUI](https://nitro-ui.com) apps: a port of
[react-native-nitro-geolocation](https://github.com/jingjing2222/react-native-nitro-geolocation) to Nitro 1.0.

- [`packages/nitro-geolocation`](packages/nitro-geolocation): the module. See its
  [README](packages/nitro-geolocation/README.md) for installation and usage.
- [`example`](example): a NitroUI app that exercises permission, position, watch, background tracking, geofencing, geocoding and heading.

## Run the example

```sh
bun install
```

```sh
bun run example start
```

In a second terminal, pass a simulator UDID or an adb serial:

```sh
bun run example ios --device <UDID>
```

```sh
bun run example android --device <adb-serial>
```

The toolchain versions NitroUI needs (Xcode, JDK, Android SDK and NDK) are listed in the `nitro-ui-cli` README.
