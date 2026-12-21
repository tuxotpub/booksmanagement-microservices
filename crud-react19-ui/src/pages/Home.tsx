import Box from '@mui/material/Box';
import { Link } from 'react-router';

const tileSx = {
  aspectRatio: '2 / 1',
  display: 'flex',
  alignItems: 'center',
  justifyContent: 'center',
  overflow: 'hidden',
};

export function Home() {
  return (
    <div className="container mt-5">
      <Box sx={{ display: 'grid', gridTemplateColumns: 'repeat(2, minmax(0, 1fr))', gap: '20px' }}>
        <Box sx={tileSx}>
          <Link to="/employee">
            <img src="/assets/simple crud operations.png" alt="Simple CRUD operations" />
          </Link>
        </Box>
        {[1, 2, 3].map((tile) => (
          <Box key={tile} sx={tileSx}>
            <img src="/assets/coming soon.png" alt="Coming soon" />
          </Box>
        ))}
      </Box>
    </div>
  );
}
