type ApplicationConfig = {
    scope: string,
    redirectUri: string,
    clientApplicationId: string,
    idpBaseUrl: string
    apiBaseUrl: string
    communicationBaseUrl: string
}

type ApplicationConfigResponse = {
    redirectUri: string,
    clientApplicationId: string,
    idpBaseUrl: string
    apiBaseUrl: string
    communicationBaseUrl: string
}

const appConfigStorageKey = "appConfig"
const defaultScope = "openid email profile"
const appConfigEndpoint = "/config.json"
let applicationConfigRequest: Promise<ApplicationConfig> | null = null

const isLogoutRequest = () => {
    const pathname = window.location.pathname
    return pathname.endsWith("/logout") || pathname.endsWith("/logout.html")
}

const toApplicationConfig = (configData: ApplicationConfigResponse): ApplicationConfig => ({
    scope: defaultScope,
    redirectUri: configData.redirectUri,
    clientApplicationId: configData.clientApplicationId,
    idpBaseUrl: configData.idpBaseUrl,
    apiBaseUrl: configData.apiBaseUrl,
    communicationBaseUrl: configData.communicationBaseUrl,
})

const loadApplicationConfigFromCache = (): ApplicationConfig | null => {
    const cachedConfig = window.sessionStorage.getItem(appConfigStorageKey)

    if (!cachedConfig) {
        return null
    }

    try {
        return toApplicationConfig(JSON.parse(cachedConfig) as ApplicationConfigResponse)
    } catch (e) {
        window.sessionStorage.removeItem(appConfigStorageKey)
        return null
    }
}

const loadApplicationConfigFromServer = async (): Promise<ApplicationConfig> => {
    const response = await fetch(appConfigEndpoint, {
        method: "GET",
        headers: {
            "Accept": "application/json",
        },
    })

    if (!response.ok) {
        throw new Error(`Unable to load application configuration: ${response.status}`)
    }

    return toApplicationConfig(await response.json() as ApplicationConfigResponse)
}

const cacheApplicationConfig = (configData: ApplicationConfig) => {
    window.sessionStorage.setItem(appConfigStorageKey, JSON.stringify(configData))
}

export const clearApplicationConfigCache = () => {
    window.sessionStorage.removeItem(appConfigStorageKey)
    applicationConfigRequest = null
}

export const applicationConfigLoader = async () => {
    const logoutRequest = isLogoutRequest()
    const cachedConfig = loadApplicationConfigFromCache()

    if (cachedConfig) {
        if (logoutRequest) {
            clearApplicationConfigCache()
        }
        return cachedConfig
    }

    if (!applicationConfigRequest) {
        applicationConfigRequest = loadApplicationConfigFromServer()
            .catch((e) => {
                applicationConfigRequest = null
                throw e
            })
    }

    const configData = await applicationConfigRequest

    if (!logoutRequest) {
        cacheApplicationConfig(configData)
    } else {
        clearApplicationConfigCache()
    }

    return configData
}

export async function getIdpBaseUrl() {
    const appConfig = await applicationConfigLoader()
    return appConfig.idpBaseUrl;
}

export async function getApiBaseUrl() {
    const appConfig = await applicationConfigLoader()
    return appConfig.apiBaseUrl;
}

// the email and SMS templates are the communication server's (docs/adr/0002)
export async function getCommunicationBaseUrl() {
    const appConfig = await applicationConfigLoader()
    return appConfig.communicationBaseUrl;
}
