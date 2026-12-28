{
  description = "Galleon development environment";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs =
    { nixpkgs, ... }:
    let
      system = "x86_64-linux";
      pkgs = import nixpkgs {
        inherit system;
        config = {
          allowUnfree = true;
          # Accepts https://developer.android.com/studio/terms
          android_sdk.accept_license = true;
        };
      };

      buildToolsVersion = "37.0.0";

      mkShell =
        { withEmulator }:
        let
          android = pkgs.androidenv.composeAndroidPackages {
            platformVersions = [ "37.2" ];
            buildToolsVersions = [ buildToolsVersion ];
            includeCmake = false;
            includeEmulator = withEmulator;
            includeSystemImages = withEmulator;
            systemImageTypes = [ "google_apis_ps16k" ];
            abiVersions = [ "x86_64" ];
          };
          sdk = "${android.androidsdk}/libexec/android-sdk";
        in
        pkgs.mkShell {
          packages = [
            pkgs.jdk21
            android.androidsdk
          ];
          # Tells dev.sh that it is already in a shell with the emulator.
          GALLEON_DEV_SHELL = withEmulator;
          JAVA_HOME = pkgs.jdk21.home;
          ANDROID_HOME = sdk;
          # GitHub runners preset this, and Gradle rejects two different paths.
          ANDROID_SDK_ROOT = sdk;
          # The aapt2 that Gradle downloads does not run on NixOS.
          GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdk}/build-tools/${buildToolsVersion}/aapt2";
        };
    in
    {
      devShells.${system} = {
        default = mkShell { withEmulator = true; };
        ci = mkShell { withEmulator = false; };
      };
    };
}
