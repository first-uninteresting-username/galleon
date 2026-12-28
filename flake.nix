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

      android = pkgs.androidenv.composeAndroidPackages {
        platformVersions = [ "37.2" ];
        buildToolsVersions = [ buildToolsVersion ];
        includeCmake = false;
        includeEmulator = false;
        includeSystemImages = false;
      };
      sdk = "${android.androidsdk}/libexec/android-sdk";
    in
    {
      devShells.${system}.default = pkgs.mkShell {
        packages = [
          pkgs.jdk21
          android.androidsdk
        ];
        # Tells dev.sh that it is already in this shell.
        GALLEON_DEV_SHELL = true;
        JAVA_HOME = pkgs.jdk21.home;
        ANDROID_HOME = sdk;
        # GitHub runners preset this, and Gradle rejects two different paths.
        ANDROID_SDK_ROOT = sdk;
        # The aapt2 that Gradle downloads does not run on NixOS.
        GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdk}/build-tools/${buildToolsVersion}/aapt2";
      };
    };
}
