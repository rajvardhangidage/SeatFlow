import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import { Login } from './AuthPages'
import { ApiError } from '../api/client'

const login = vi.fn()
vi.mock('../auth/AuthContext', () => ({ useAuth: () => ({ login, register: vi.fn() }) }))

describe('Login page', () => {
  it('submits the email and password', async () => {
    login.mockResolvedValueOnce(undefined)
    render(<MemoryRouter><Login /></MemoryRouter>)
    await userEvent.type(screen.getByLabelText('Email'), 'a@b.com')
    await userEvent.type(screen.getByLabelText('Password'), 'secret123')
    await userEvent.click(screen.getByRole('button', { name: 'Log in' }))
    await waitFor(() => expect(login).toHaveBeenCalledWith('a@b.com', 'secret123'))
  })

  it('shows the server message when login fails', async () => {
    login.mockRejectedValueOnce(new ApiError(401, 'Invalid email or password'))
    render(<MemoryRouter><Login /></MemoryRouter>)
    await userEvent.type(screen.getByLabelText('Email'), 'a@b.com')
    await userEvent.type(screen.getByLabelText('Password'), 'wrong')
    await userEvent.click(screen.getByRole('button', { name: 'Log in' }))
    expect(await screen.findByText('Invalid email or password')).toBeInTheDocument()
  })
})
