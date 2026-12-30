pluginManagement { repositories { maven { url=uri("file:///home/hatch/workspace/tools/local-maven"); metadataSources{gradleMetadata();mavenPom();artifact()} }; google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { maven { url=uri("file:///home/hatch/workspace/tools/local-maven"); metadataSources{gradleMetadata();mavenPom();artifact()} }; google(); mavenCentral() } }
rootProject.name="JiboA"; include(":app")
